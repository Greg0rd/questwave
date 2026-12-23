package com.questwave.player.model.libQP;

import com.questwave.player.helpers.utils.PathUtil;
import static com.questwave.player.helpers.utils.FileUtil.createFindDFile;
import static com.questwave.player.helpers.utils.FileUtil.createFindDFolder;
import static com.questwave.player.helpers.utils.FileUtil.documentWrap;
import static com.questwave.player.helpers.utils.FileUtil.getFileContents;
import static com.questwave.player.helpers.utils.PathUtil.isInsideRoot;
import static com.questwave.player.helpers.utils.StringUtil.getStringOrEmpty;
import static com.questwave.player.helpers.utils.StringUtil.isNotEmpty;
import static com.questwave.player.helpers.utils.ThreadUtil.isSameThread;
import static com.questwave.player.helpers.utils.ThreadUtil.throwIfNotMainThread;
import static com.questwave.player.helpers.utils.StringUtil.isNullOrEmpty;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Build;
import android.os.Environment;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.content.ContentResolver;

import androidx.annotation.NonNull;
import androidx.documentfile.provider.DocumentFile;
import androidx.annotation.Nullable;

import com.anggrayudi.storage.file.DocumentFileCompat;
import com.anggrayudi.storage.file.DocumentFileType;
import com.anggrayudi.storage.file.MimeType;

import com.questwave.player.R;
import com.questwave.player.helpers.diagnostics.QuestLog;
import com.questwave.player.dto.libQP.ActionData;
import com.questwave.player.dto.libQP.ErrorData;
import com.questwave.player.dto.libQP.GetVarValuesResponse;
import com.questwave.player.dto.libQP.ObjectData;
import com.questwave.player.helpers.utils.FolderListing;
import com.questwave.player.helpers.utils.MediaSource;
import com.questwave.player.helpers.utils.StreamUtil;
import com.questwave.player.model.service.AudioPlayer;
import com.questwave.player.model.service.GameContentResolver;
import com.questwave.player.model.service.HtmlProcessor;
import com.questwave.player.ui.game.GameInterface;
import com.questwave.player.helpers.utils.SafeFileWriter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

public class LibQpProxyImpl implements LibQpProxy, LibQpCallbacks {
    private final String TAG = this.getClass().getSimpleName();

    private final ReentrantLock libQspLock = new ReentrantLock();
    private final GameState gameState = new GameState();
    // QSP 5.9.5 is always available; QSP 5.7.0 is loaded only when a game asks for it.
    // The engine in use is switched on the engine thread (see start), so commands queued by
    // the previous session still run on the engine they were meant for.
    private final NativeMethods defaultNative = new NativeMethods(this);
    private NativeMethodsLegacy legacyNative;
    private volatile QspNative nativeMethods = defaultNative;
    private volatile QspEngine engine = QspEngine.DEFAULT;

    // QSP keeps global state, so one thread owns the engine for the whole process.
    // Init, game commands and teardown of successive sessions are queued on it in
    // order and can never run concurrently.
    //
    // The engine allows 2000 nested calls (gs, func, dynamic...), which can need several MB
    // of native stack; a normal thread has about 1 MB, so the thread gets a larger one.
    private static final long ENGINE_STACK_BYTES = 16L * 1024 * 1024;
    // QSP_ERR_CANTLOADFILE in qsp/bindings/qsp.h (the list starts at QSP_ERR_INTERNAL = 10):
    // the engine reports it when a save is not in a format it can read.
    private static final int QSP_ERR_CANTLOADFILE = 15;
    // A script that runs longer than this is reported (and again every such period).
    private static final long LONG_SCRIPT_MS = 5000;
    private final Thread libQspThread;
    private final Handler libQspHandler;
    private final Handler watchdogHandler = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.atomic.AtomicLong jobSequence =
            new java.util.concurrent.atomic.AtomicLong();
    private volatile boolean jobRunning;
    private volatile long jobWaitedMs;
    private volatile String currentCommand;
    private boolean isStarted; // main thread only
    private volatile long gameStartTime;
    private volatile long lastMsCountCallTime;
    private volatile GameInterface gameInterface;
    // Set when the COUNTER location fails. The counter is not run again until the player
    // does something (action, command, load, restart), so one error is one dialog.
    private volatile boolean counterFaulted;

    private final Context context;
    private final GameContentResolver gameContentResolver;
    private String gameRootPath; // used on the engine thread only
    private boolean blockedAccessReported;
    // Set on the engine thread when a file the game includes could not be read, and the
    // system does not give "all files access": the load error then offers the settings.
    private volatile boolean filesAccessMissing;
    private final HtmlProcessor htmlProcessor;
    private final AudioPlayer audioPlayer;

    public LibQpProxyImpl(
            Context context,
            GameContentResolver gameContentResolver,
            HtmlProcessor htmlProcessor,
            AudioPlayer audioPlayer) {
        this.context = context;
        this.gameContentResolver = gameContentResolver;
        this.htmlProcessor = htmlProcessor;
        this.audioPlayer = audioPlayer;
        final var handlerRef = new AtomicReference<Handler>();
        final var ready = new CountDownLatch(1);
        libQspThread = new Thread(null , () -> {
            QuestLog.registerEngineThread(android.os.Process.myTid());
            Looper.prepare();
            handlerRef.set(new Handler(Looper.myLooper()));
            ready.countDown();
            Looper.loop();
        } , "libQsp" , ENGINE_STACK_BYTES);
        libQspThread.start();
        boolean interrupted = false;
        while (true) {
            try {
                ready.await();
                break;
            } catch (InterruptedException ex) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        libQspHandler = handlerRef.get();
    }

    private void runOnQspThread(final Runnable runnable) {
        throwIfNotMainThread();
        if (!isStarted) {
            Log.w(TAG ,"Lib service has not been started!");
            return;
        }
        postToQspThread(runnable);
    }

    private void postToQspThread(final Runnable runnable) {
        libQspHandler.post(() -> {
            libQspLock.lock();
            final var job = jobSequence.incrementAndGet();
            final var startedAt = android.os.SystemClock.elapsedRealtime();
            jobWaitedMs = 0;
            final var check = new Runnable() {
                private int reports;

                @Override
                public void run() {
                    if (jobSequence.get() != job || !jobRunning) return;
                    reports++;
                    var running = android.os.SystemClock.elapsedRealtime() - startedAt;
                    QuestLog.event("Engine" , "A script has been running for " + running
                            + " ms (of that " + jobWaitedMs + " ms in WAIT or waiting for the player)"
                            + (currentCommand == null ? "" : ", command: [" + currentCommand + "]")
                            + "; the engine handles nothing else, closing the game waits for it");
                    // The CPU time shows whether it works or waits; the stack, where it is.
                    QuestLog.logEngineCpu();
                    if (reports <= 2) QuestLog.dumpEngineThread("long script");
                    if (reports < 12) watchdogHandler.postDelayed(this , LONG_SCRIPT_MS);
                }
            };
            jobRunning = true;
            watchdogHandler.postDelayed(check , LONG_SCRIPT_MS);
            try {
                runnable.run();
            } catch (RuntimeException ex) {
                // Do not take the whole app down: the player may still be able to save.
                Log.e(TAG ,"Engine command failed", ex);
                showError(R.string.engineCommandFailed);
            } finally {
                jobRunning = false;
                watchdogHandler.removeCallbacks(check);
                var took = android.os.SystemClock.elapsedRealtime() - startedAt;
                if (took >= LONG_SCRIPT_MS) {
                    QuestLog.count("longScripts");
                    QuestLog.max("scriptMs" , took);
                    QuestLog.event("Engine" , "The script finished after " + took + " ms (of that "
                            + jobWaitedMs + " ms in WAIT or waiting for the player)"
                            + (currentCommand == null ? "" : ", command: [" + currentCommand + "]"));
                    QuestLog.logEngineCpu();
                }
                currentCommand = null;
                libQspLock.unlock();
            }
        });
    }

    /**
     * Whether a path coming from game code may be opened. Games are limited to the
     * folder they were started from; the player is told once per run.
     */
    private boolean isAllowedGameFile(String path) {
        if (isInsideRoot(path, gameRootPath)) return true;

        Log.w(TAG, "Blocked access to a file outside the game folder");
        var inter = gameInterface;
        if (inter != null && !blockedAccessReported) {
            blockedAccessReported = true;
            inter.showError(context.getString(R.string.outsideGameFolder, path));
        }
        return false;
    }

    private String allowedImage(String path) {
        return isNotEmpty(path) && !isAllowedGameFile(path) ? "" : path;
    }

    private boolean loadGameWorld() {
        byte[] gameData;
        var tempGameFile = documentWrap(gameState.gameFile);

        try (var in = tempGameFile.openInputStream(context)) {
            try (var out = new ByteArrayOutputStream()) {
                if (in != null) {
                    StreamUtil.copy(in, out);
                    gameData = out.toByteArray();
                } else {
                    throw new IOException();
                }
            }
        } catch (IOException | SecurityException ex) {
            Log.e(TAG ,"Failed to load the game world", ex);
            showError(R.string.gameLoadFailed);
            return false;
        }

        var fileName = tempGameFile.getAbsolutePath(context);
        // OPENQST may move the quest into a subfolder; the limit stays here.
        gameRootPath = fileName.substring(0, Math.max(fileName.lastIndexOf('/'), 0));
        blockedAccessReported = false;
        var builtWith = SaveHeader.gameVersionOf(gameData);
        QuestLog.event("Engine" , "The game file " + gameData.length + " bytes, header version "
                + (builtWith == null ? "unknown" : builtWith) + ", engine QSP " + engine.version());
        if (!nativeMethods.QSPLoadGameWorldFromData(gameData, gameData.length, fileName)) {
            // A game that does not open on the current engine may be written for the old
            // one: say so, and let the player try it with one tap.
            showQspError((ErrorData) nativeMethods.QSPGetLastErrorData() ,
                    engine == QspEngine.QSP_5_9_5);
            return false;
        }

        return true;
    }

    private void showLastQspError() {
        showQspError((ErrorData) nativeMethods.QSPGetLastErrorData());
    }

    private void showQspError(@Nullable ErrorData errorData) {
        showQspError(errorData , false);
    }

    private void showQspError(@Nullable ErrorData errorData , boolean offerOldEngine) {
        if (errorData == null) {
            Log.e(TAG, "The engine reported an error but gave no details");
            deliverError(context.getString(R.string.gameLoadFailed) , offerOldEngine);
            return;
        }
        var locName = getStringOrEmpty(errorData.locName);
        var desc = getStringOrEmpty(nativeMethods.QSPGetErrorDesc(errorData.errorNum));
        final var message = String.format(
                Locale.getDefault(),
                "Location: %s\nAction: %d\nLine: %d\nError number: %d\nDescription: %s",
                locName,
                errorData.index,
                errorData.line,
                errorData.errorNum,
                desc);
        Log.e(TAG,message);
        QuestLog.count("gameErrors");
        QuestLog.error("Exec" , "Engine error (QSP " + engine.version() + "): "
                + message.replace('\n' , ' ') , null);
        deliverError(message , offerOldEngine);
    }

    /** Shows an engine error; the button depends on what probably caused it. */
    private void deliverError(String text , boolean offerOldEngine) {
        var inter = gameInterface;
        if (inter == null) return;
        if (filesAccessMissing) {
            filesAccessMissing = false;
            inter.showErrorWithFilesAccessOffer(text);
        } else if (offerOldEngine) {
            inter.showErrorWithEngineOffer(text);
        } else {
            inter.showError(text);
        }
    }

    private void showError(int messageId) {
        var inter = gameInterface;
        if (inter != null) {
            inter.showError(context.getString(messageId));
        }
    }

    /**
     * Loads the interface configuration - using HTML, font and colors - from the library.
     *
     * @return <code>true</code> if the configuration has changed, otherwise <code>false</code>
     */
    private boolean loadInterfaceConfiguration() {
        var config = gameState.interfaceConfig;
        boolean changed = false;

        var htmlResult = (GetVarValuesResponse) nativeMethods.QSPGetVarValues("USEHTML", 0);
        if (htmlResult.isSuccess) {
            boolean useHtml = htmlResult.intValue != 0;
            if (config.useHtml != useHtml) {
                config.useHtml = useHtml;
                changed = true;
            }
        }
        var fSizeResult = (GetVarValuesResponse) nativeMethods.QSPGetVarValues("FSIZE", 0);
        if (fSizeResult.isSuccess && config.fontSize != fSizeResult.intValue) {
            config.fontSize = fSizeResult.intValue;
            changed = true;
        }
        var bColorResult = (GetVarValuesResponse) nativeMethods.QSPGetVarValues("BCOLOR", 0);
        if (bColorResult.isSuccess && config.backColor != bColorResult.intValue) {
            config.backColor = bColorResult.intValue;
            changed = true;
        }
        var fColorResult = (GetVarValuesResponse) nativeMethods.QSPGetVarValues("FCOLOR", 0);
        if (fColorResult.isSuccess && config.fontColor != fColorResult.intValue) {
            config.fontColor = fColorResult.intValue;
            changed = true;
        }
        var lColorResult = (GetVarValuesResponse) nativeMethods.QSPGetVarValues("LCOLOR", 0);
        if (lColorResult.isSuccess && config.linkColor != lColorResult.intValue) {
            config.linkColor = lColorResult.intValue;
            changed = true;
        }

        return changed;
    }

    @NonNull
    private ArrayList<QpListItem> getActions() {
        ArrayList<QpListItem> actions = new ArrayList<>();
        var count = nativeMethods.QSPGetActionsCount();
        for (int i = 0; i < count; ++i) {
            var actionData = (ActionData) nativeMethods.QSPGetActionData(i);
            var action = new QpListItem();
            action.pathToImage = allowedImage(actionData.image);
            action.text = gameState.interfaceConfig.useHtml ?
                    htmlProcessor.removeHTMLTags(actionData.name) : actionData.name;
            actions.add(action);
        }
        return actions;
    }

    /** The full path of an image which an object's name refers to as HTML. */
    private String pathOfImageInName(String src , String gameDirPath) {
        var relPath = src.replace('\\', '/');
        while (relPath.startsWith("/")) {
            relPath = relPath.substring(1);
        }
        return allowedImage(gameDirPath + "/" + relPath);
    }

    @NonNull
    private ArrayList<QpListItem> getObjects() {
        ArrayList<QpListItem> objects = new ArrayList<>();
        var count = nativeMethods.QSPGetObjectsCount();
        // The path of the game folder is the same for all objects, and asking for it costs a lookup.
        String gameDirPath = null;
        for (int i = 0; i < count; i++) {
            var objectResult = (ObjectData) nativeMethods.QSPGetObjectData(i);
            var object = new QpListItem();
            var imageInName = objectResult.name.contains("<img")
                    && htmlProcessor.hasHTMLTags(objectResult.name)
                    ? htmlProcessor.getSrcDir(objectResult.name) : null;
            if (isNotEmpty(imageInName)) {
                if (gameDirPath == null) {
                    gameDirPath = documentWrap(gameState.gameDir).getAbsolutePath(context);
                }
                object.pathToImage = pathOfImageInName(imageInName , gameDirPath);
            } else {
                object.pathToImage = allowedImage(objectResult.image);
                object.text = gameState.interfaceConfig.useHtml ?
                        htmlProcessor.removeHTMLTags(objectResult.name) : objectResult.name;
            }
            objects.add(object);
        }
        return objects;
    }

    // region LibQpProxy

    @Override
    public void start(final QspEngine requested) {
        throwIfNotMainThread();
        if (isStarted) return;
        isStarted = true;
        final var selected = requested == null ? QspEngine.DEFAULT : requested;
        // The proxy is created before QuestLog starts, so the thread is reported here.
        QuestLog.event("Engine" , "Engine thread '" + libQspThread.getName() + "' (id "
                + libQspThread.getId() + ") with a stack of "
                + (ENGINE_STACK_BYTES / 1024 / 1024) + " MB");
        // The switch happens here, after everything queued before it has run. Loading the
        // library of the old engine is disk work, so it is done on the engine thread too.
        postToQspThread(() -> {
            var useEngine = selected;
            QspNative useNative = null;
            if (useEngine == QspEngine.QSP_5_7_0) {
                useNative = legacyEngine();
                if (useNative == null) useEngine = QspEngine.DEFAULT;
            }
            if (useNative == null) useNative = defaultNative;
            QuestLog.event("Engine" , "QSP engine for this game: " + useEngine.version());
            nativeMethods = useNative;
            engine = useEngine;
            if (!useNative.QSPInit()) {
                // The calls that follow would find no callbacks; say why they fail.
                Log.e(TAG , "QSP " + useEngine.version() + " could not be initialised");
                QuestLog.error("Engine" , "QSP " + useEngine.version()
                        + " could not be initialised; see the QuestwaveQSP lines of the system log" , null);
            }
        });
    }

    @Override
    public QspEngine getEngine() {
        return engine;
    }

    /** Loads the QSP 5.7.0 library on first use; null if it cannot be loaded. */
    @Nullable
    private NativeMethodsLegacy legacyEngine() {
        if (legacyNative != null) return legacyNative;
        try {
            legacyNative = new NativeMethodsLegacy(this);
        } catch (UnsatisfiedLinkError | ExceptionInInitializerError ex) {
            Log.e(TAG , "The QSP 5.7.0 library cannot be loaded" , ex);
            QuestLog.error("Engine" , "The QSP 5.7.0 library cannot be loaded; QSP 5.9.5 is used" , ex);
        }
        return legacyNative;
    }

    @Override
    public void stop() {
        throwIfNotMainThread();
        if (!isStarted) return;
        isStarted = false;
        gameState.gameRunning = false;
        if (libQspLock.isLocked()) {
            QuestLog.event("Engine" , "The game is closed while the engine is still busy"
                    + (currentCommand == null ? "" : " with [" + currentCommand + "]")
                    + "; shutting down waits until it finishes");
        }
        // Queued after any pending command, so e.g. a just-requested save still runs.
        // The engine in use is read on the engine thread: by then every start queued before
        // this has run, and a start queued after it has not.
        postToQspThread(() -> {
            nativeMethods.QSPDeInit();
            gameState.reset();
        });
    }

    @Override
    public boolean isStarted() {
        throwIfNotMainThread();
        return isStarted;
    }

    public void enableDebugMode (boolean isDebug) {
        runOnQspThread(() -> nativeMethods.QSPEnableDebugMode(isDebug));
    }

    // Both are static strings in the library: no initialised engine is required.
    // They describe the default engine, which "About" shows.
    public String getVersionQSP () {
        return defaultNative.QSPGetVersion();
    }

    public String getCompiledDateTime () {
        return defaultNative.QSPGetCompiledDateTime();
    }

    @Override
    public void runGame(final String id,
                        final String title,
                        final DocumentFile dir,
                        final DocumentFile file) {
        counterFaulted = false;
        runOnQspThread(() -> doRunGame(id, title, dir, file));
    }

    private void doRunGame(final String id,
                           final String title,
                           final DocumentFile dir,
                           final DocumentFile file) {
        var inter = gameInterface;
        if (inter == null) return;
        inter.doWithCounterDisabled(() -> {
            audioPlayer.closeAllFiles();
            gameState.reset();
            if (dir == null || file == null) {
                Log.e(TAG ,"Game folder or game file is not accessible");
                showError(R.string.gameLoadFailed);
                inter.onGameStateChanged();
                return;
            }
            gameState.gameId = id;
            gameState.gameTitle = title;
            gameState.gameDir = dir;
            gameState.saveRootDir = dir;
            gameState.gameFile = file;
            gameContentResolver.setGameDir(dir , context);
            filesAccessMissing = false;
            if (!loadGameWorld()) {
                inter.onGameStateChanged();
                return;
            }
            gameState.gameRunning = true;
            inter.onGameStateChanged();
            gameStartTime = SystemClock.elapsedRealtime();
            lastMsCountCallTime = 0;
            if (!nativeMethods.QSPRestartGame(true)) {
                showLastQspError();
            }
        });
    }

    @Override
    public void restartGame() {
        counterFaulted = false;
        runOnQspThread(() ->
                doRunGame(gameState.gameId, gameState.gameTitle,
                        gameState.gameDir, gameState.gameFile));
    }

    @Override
    public void loadGameState(final Uri uri) {
        counterFaulted = false;
        if (!isSameThread(libQspThread)) {
            runOnQspThread(() -> loadGameState(uri));
            return;
        }
        if (uri == null) return;
        final var started = SystemClock.uptimeMillis();
        QuestLog.event("Load", "Loading the game state from " + uri);
        final byte[] gameData;
        try (var in = context.getContentResolver().openInputStream(uri)) {
            try (var out = new ByteArrayOutputStream()) {
                if (in != null) {
                    StreamUtil.copy(in, out);
                    gameData = out.toByteArray();
                } else {
                    throw new IOException("Input is NULL!");
                }
            }
        } catch (IOException | SecurityException ex) {
            Log.e(TAG,"Failed to load game state", ex);
            QuestLog.error("Load", "Cannot read the save " + uri, ex);
            showError(R.string.loadSaveFailed);
            return;
        }
        QuestLog.event("Load", "Read " + gameData.length + " bytes in " + (SystemClock.uptimeMillis() - started)
                + " ms; the engine starts to parse them");
        QuestLog.logEngineCpu();
        // The engines do not load each other's saves. The engine version is written into the
        // save itself, so a save of the other engine is recognised before it is tried.
        var saveEngine = SaveHeader.engineOf(gameData);
        if (saveEngine != null && saveEngine != engine) {
            QuestLog.error("Load", "The save " + uri + " was made with QSP " + saveEngine.version()
                    + ", the game runs on QSP " + engine.version() + "; it was not loaded", null);
            if (gameInterface != null) {
                gameInterface.showError(context.getString(R.string.saveOtherEngine,
                        saveEngine.version(), engine.version()));
            }
            return;
        }
        if (!nativeMethods.QSPOpenSavedGameFromData(gameData, gameData.length, true)) {
            // The engine rejects saves it cannot read (another engine, or a damaged file). Keep the technical
            // details in logcat, but show the player a clear message.
            var errorData = (ErrorData) nativeMethods.QSPGetLastErrorData();
            if (errorData != null) {
                Log.e(TAG, "Failed to load save: " + getStringOrEmpty(nativeMethods.QSPGetErrorDesc(errorData.errorNum)));
            }
            QuestLog.error("Load", "The engine rejected the save " + uri + " (" + gameData.length
                    + " bytes), error "
                    + (errorData == null ? "unknown" : errorData.errorNum + ": "
                    + getStringOrEmpty(nativeMethods.QSPGetErrorDesc(errorData.errorNum))), null);
            if (errorData == null || errorData.errorNum == QSP_ERR_CANTLOADFILE) {
                if (gameInterface != null) {
                    gameInterface.showError(context.getString(R.string.incompatibleSave));
                }
            } else {
                // The save was read and the game state was replaced; the ONGLOAD script of
                // the game failed. The engine does not refresh the screen after an error,
                // so do it here, and show the game's own error instead of blaming the file.
                RefreshInt();
                showQspError(errorData);
            }
            return;
        }
        final var loadedMs = SystemClock.uptimeMillis() - started;
        QuestLog.count("loads");
        QuestLog.max("loadMs" , loadedMs);
        QuestLog.event("Load", "Loaded " + gameData.length + " bytes in " + loadedMs + " ms");
    }

    @Override
    public void saveGameState(final Uri uri) {
        saveGameState(uri , null);
    }

    @Override
    public void saveGameState(final Uri uri , @Nullable final Runnable onSaved) {
        if (!isSameThread(libQspThread)) {
            runOnQspThread(() -> saveGameState(uri , onSaved));
            return;
        }
        if (uri == null) return;
        final var started = SystemClock.uptimeMillis();
        QuestLog.event("Save", "Saving the game state to " + uri);
        byte[] gameData = nativeMethods.QSPSaveGameAsData(false);
        if (gameData == null) {
            Log.e(TAG,"The engine returned no save data");
            QuestLog.error("Save", "The engine returned no save data for " + uri, null);
            showError(R.string.saveFailed);
            return;
        }
        try {
            writeSave(uri, gameData);
            if (onSaved != null) onSaved.run();
            final var savedMs = SystemClock.uptimeMillis() - started;
            QuestLog.count("saves");
            QuestLog.max("saveMs" , savedMs);
            QuestLog.event("Save", "Saved " + gameData.length + " bytes in " + savedMs + " ms");
            var inter = gameInterface;
            if (inter != null) inter.onSavesChanged();
        } catch (IOException | SecurityException ex) {
            Log.e(TAG,"Failed to save the game state", ex);
            QuestLog.error("Save", "Cannot write the save " + uri, ex);
            showError(R.string.saveFailed);
        }
    }

    private void writeSave(Uri uri, byte[] gameData) throws IOException {
        // Keeps the previous save intact if writing fails, where the file is reachable.
        var file = localFileOf(uri);
        if (file != null && SafeFileWriter.replace(file, gameData)) {
            QuestLog.event("Save", "Written through a temporary file: " + file);
            return;
        }
        if (file != null && replaceThroughFolder(file, gameData)) {
            QuestLog.event("Save", "Written through a temporary file in the chosen folder: " + file);
            return;
        }
        QuestLog.event("Save", "Written through the provider stream"
                + (file == null ? "" : " (the safe replace of " + file + " failed)"));

        // Other providers offer no atomic replace. "wt": plain "w" does not truncate on
        // newer Android, which would leave the tail of a longer previous save in the file.
        try (var out = context.getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) {
                throw new IOException("Output is NULL!");
            }
            out.write(gameData);
        }
    }

    /** The same safe replace without "all files access", through the folder permission. */
    private boolean replaceThroughFolder(File file, byte[] gameData) throws IOException {
        var parentPath = file.getParent();
        if (parentPath == null) return false;
        final var started = SystemClock.uptimeMillis();
        var parent = DocumentFileCompat.fromFullPath(context , parentPath ,
                DocumentFileType.FOLDER , true , false);
        if (parent == null) return false;
        final var folderFound = SystemClock.uptimeMillis();
        var listing = new FolderListing(context);
        final var steps = new long[3]; // listed, write started, write finished
        var replaced = SafeFileWriter.replace(parent , file.getName() , gameData ,
                (folder , names) -> {
                    var found = listing.find(folder , names);
                    steps[0] = SystemClock.uptimeMillis();
                    return found;
                } ,
                target -> {
                    steps[1] = SystemClock.uptimeMillis();
                    var stream = context.getContentResolver()
                            .openOutputStream(target.getUri() , "wt");
                    if (stream == null) return null;
                    return new FilterOutputStream(stream) {
                        @Override
                        public void write(byte[] data , int offset , int length) throws IOException {
                            out.write(data , offset , length); // not byte by byte
                        }

                        @Override
                        public void close() throws IOException {
                            super.close();
                            steps[2] = SystemClock.uptimeMillis();
                        }
                    };
                });
        if (replaced) {
            QuestLog.event("Save" , "Safe replace: folder found in " + (folderFound - started)
                    + " ms, listed in " + (steps[0] - folderFound)
                    + " ms, temporary file created in " + (steps[1] - steps[0])
                    + " ms, written in " + (steps[2] - steps[1])
                    + " ms, renamed in " + (SystemClock.uptimeMillis() - steps[2]) + " ms");
        }
        return replaced;
    }

    @Nullable
    private File localFileOf(Uri uri) {
        String path = null;
        if (ContentResolver.SCHEME_FILE.equals(uri.getScheme())) {
            path = uri.getPath();
        } else if ("com.android.externalstorage.documents".equals(uri.getAuthority())) {
            // Only this provider maps its documents to plain files predictably.
            var document = DocumentFile.fromSingleUri(context, uri);
            if (document != null) {
                path = documentWrap(document).getAbsolutePath(context);
            }
        }
        return isNullOrEmpty(path) ? null : new File(path);
    }

    @Override
    public void onActionClicked(final int index , final java.util.List<QpListItem> shown) {
        counterFaulted = false;
        runOnQspThread(() -> {
            // The engine accepts a wrong index and then runs the action that was selected
            // before, so a tap on a list that has changed meanwhile (a quick second tap,
            // or a tap queued while the game changed the actions) must not reach it.
            var current = gameState.actions;
            if (shown != current || index < 0 || index >= current.size()) {
                QuestLog.event("Exec" , "Ignored a tap on an outdated action list: index "
                        + index + ", the game has " + current.size() + " actions"
                        + (shown == current ? "" : ", the list was replaced"));
                return;
            }
            if (!nativeMethods.QSPSetSelActionIndex(index, false)) {
                showLastQspError();
            }
            if (!nativeMethods.QSPExecuteSelActionCode(true)) {
                showLastQspError();
            }
        });
    }

    @Override
    public void onObjectSelected(final int index) {
        counterFaulted = false;
        runOnQspThread(() -> {
            if (!nativeMethods.QSPSetSelObjectIndex(index, true)) {
                showLastQspError();
            }
        });
    }

    @Override
    public void onInputAreaClicked() {
        final var inter = gameInterface;
        if (inter == null) return;
        counterFaulted = false;
        runOnQspThread(() -> {
            var input = inter.showInputDialog("userInputTitle");
            nativeMethods.QSPSetInputStrText(input);
            if (!nativeMethods.QSPExecUserInput(true)) {
                showLastQspError();
            }
        });
    }

    @Override
    public void onUseExecutorString() {
        final var inter = gameInterface;
        if (inter == null) return;
        counterFaulted = false;
        runOnQspThread(() -> {
            var input = inter.showExecutorDialog("execStringTitle");
            if (!nativeMethods.QSPExecString(input, true)) {
                showLastQspError();
            }
        });
    }

    @Override
    public void execute(final String code) {
        counterFaulted = false;
        runOnQspThread(() -> {
            currentCommand = code == null ? null : (code.length() > 120 ? code.substring(0 , 120) + "..." : code);
            var started = android.os.SystemClock.elapsedRealtime();
            var done = nativeMethods.QSPExecString(code, true);
            var ms = android.os.SystemClock.elapsedRealtime() - started;
            if (done) {
                QuestLog.event("Exec" , "Executed in " + ms + " ms"
                        + (jobWaitedMs > 0 ? " (of that " + jobWaitedMs + " ms the engine waited for"
                        + " the player or WAIT)" : ""));
            } else {
                QuestLog.error("Exec" , "The engine rejected the command after " + ms
                        + " ms: [" + (code != null && code.length() > 300
                        ? code.substring(0 , 300) + "..." : code) + "]" , null);
                showLastQspError();
            }
        });
    }

    @Override
    public void executeCounter() {
        if (counterFaulted || libQspLock.isLocked()) return;
        runOnQspThread(() -> {
            if (counterFaulted) return;
            if (!nativeMethods.QSPExecCounter(true)) {
                counterFaulted = true;
                QuestLog.error("Exec" , "The COUNTER location failed; the counter is paused "
                        + "until the next action of the player" , null);
                showLastQspError();
            }
        });
    }

    @Override
    public GameState getGameState() {
        return gameState;
    }

    @Override
    public void setGameInterface(GameInterface view) {
        gameInterface = view;
    }

    @Override
    public void detachGameInterface(GameInterface view) {
        if (gameInterface == view) {
            gameInterface = null;
        }
    }

    // endregion LibQpProxy

    // region LibQpCallbacks

    @Override
    public void RefreshInt() {
        var request = new RefreshInterfaceRequest();

        var configChanged = loadInterfaceConfiguration();
        if (configChanged) {
            request.interfaceConfigChanged = true;
        }
        if (nativeMethods.QSPIsMainDescChanged()) {
            if (gameState.mainDesc != null) {
                if (!gameState.mainDesc.equals(nativeMethods.QSPGetMainDesc())) {
                    gameState.mainDesc = nativeMethods.QSPGetMainDesc();
                    request.mainDescChanged = true;
                }
            } else {
                gameState.mainDesc = nativeMethods.QSPGetMainDesc();
                request.mainDescChanged = true;
            }
        }
        if (nativeMethods.QSPIsActionsChanged()) {
            // The native side said the list changed; fetch it once (a fresh list is never
            // reference-equal to the previous one, so the old comparison always fired anyway).
            gameState.actions = getActions();
            request.actionsChanged = true;
        }
        if (nativeMethods.QSPIsObjectsChanged()) {
            // The native side said the list changed; fetch it once (a fresh list is never
            // reference-equal to the previous one, so the old comparison always fired anyway).
            gameState.objects = getObjects();
            request.objectsChanged = true;
        }
        if (nativeMethods.QSPIsVarsDescChanged()) {
            if (gameState.varsDesc != null) {
                if (!gameState.varsDesc.equals(nativeMethods.QSPGetVarsDesc())) {
                    gameState.varsDesc = nativeMethods.QSPGetVarsDesc();
                    request.varsDescChanged = true;
                }
            } else {
                gameState.varsDesc = nativeMethods.QSPGetVarsDesc();
                request.varsDescChanged = true;
            }
        }

        var inter = gameInterface;
        if (inter != null) {
            inter.refresh(request);
        }
    }

    @Override
    public void ShowPicture(String path) {
        var inter = gameInterface;
        if (inter != null && isNotEmpty(path) && isAllowedGameFile(path)) {
            inter.showPicture(path);
        }
    }

    @Override
    public void SetTimer(int msecs) {
        var inter = gameInterface;
        if (inter != null) {
            inter.setCounterInterval(msecs);
        }
    }

    @Override
    public void ShowMessage(String message) {
        var inter = gameInterface;
        if (inter != null) {
            final var since = SystemClock.elapsedRealtime();
            inter.showMessage(message);
            jobWaitedMs += SystemClock.elapsedRealtime() - since;
        }
    }

    @Override
    public void PlayFile(String path, int volume) {
        if (isNotEmpty(path) && isAllowedGameFile(path)) {
            audioPlayer.playFile(path, volume);
        }
    }

    @Override
    public boolean IsPlayingFile(final String path) {
        return isNotEmpty(path) && audioPlayer.isPlayingFile(path);
    }

    @Override
    public void CloseFile(String path) {
        if (isNotEmpty(path)) {
            audioPlayer.closeFile(path);
        } else {
            audioPlayer.closeAllFiles();
        }
    }

    @Override
    public void OpenGame(String requested) {
        var inter = gameInterface;
        if (inter != null) {
            if (requested != null) {
                final var filename = PathUtil.keepPlayerAutosave(requested , gameRootPath);
                var saveFile = new File(filename);
                // Without "all files access" the file is not visible by its path; it is
                // then found through the game folder.
                final var saveUri = isAllowedGameFile(filename)
                        ? MediaSource.toUri(context , filename) : Uri.fromFile(saveFile);
                final var saveFound = saveFile.exists() || !"file".equals(saveUri.getScheme());
                if (isAllowedGameFile(filename) && saveFound) {
                    inter.doWithCounterDisabled(() -> loadGameState(saveUri));
                } else {
                    QuestLog.event("Load", "The game asked to open " + filename + ": allowed="
                            + isAllowedGameFile(filename) + ", exists=" + saveFile.exists());
                }
            } else {
                Log.e(TAG , "Save file not found");
                inter.showLoadGamePopup();
            }
        }
    }

    @Override
    public void SaveGame(String filename) {
        var inter = gameInterface;
        if (inter != null) {
            if (filename != null) {
                var saveFile = createGameSave(PathUtil.keepPlayerAutosave(filename , gameRootPath));
                if (saveFile != null) {
                    saveGameState(saveFile.getUri());
                } else {
                    Log.e(TAG , "File not created");
                    QuestLog.error("Save" , "The save the game asked for cannot be created: "
                            + filename , null);
                    showError(R.string.saveFailed);
                }
            } else {
                inter.showSaveGamePopup();
            }
        }
    }

    /**
     * The file a script saves to, in the subfolder it names; missing folders are made.
     * OPENGAME reads the same full path.
     */
    @Nullable
    private DocumentFile createGameSave(String path) {
        var parts = PathUtil.segmentsInsideRoot(path , gameRootPath);
        var dir = gameState.saveRootDir;
        if (parts == null || dir == null) {
            // Not a path inside the game folder: keep the file in that folder, by its name.
            return createFindDFile(gameState.gameDir , MimeType.TEXT , new File(path).getName());
        }
        for (int i = 0; i < parts.length - 1; i++) {
            var child = findChild(dir , parts[i]);
            dir = child != null ? child : createFindDFolder(dir , parts[i]);
            if (dir == null || !dir.isDirectory()) return null;
        }
        var name = parts[parts.length - 1];
        var existing = findChild(dir , name);
        return existing != null ? existing : createFindDFile(dir , MimeType.TEXT , name);
    }

    /** The shared storage does not tell names apart by case, so neither does this lookup. */
    @Nullable
    private static DocumentFile findChild(DocumentFile dir , String name) {
        var exact = dir.findFile(name);
        if (exact != null) return exact;
        for (var child : dir.listFiles()) {
            if (name.equalsIgnoreCase(child.getName())) return child;
        }
        return null;
    }

    @Override
    public String InputBox(String prompt) {
        if (gameInterface == null) return null;
        final var since = SystemClock.elapsedRealtime();
        final var answer = gameInterface.showInputDialog(prompt);
        jobWaitedMs += SystemClock.elapsedRealtime() - since;
        return answer;
    }

    @Override
    public int GetMSCount() {
        var now = SystemClock.elapsedRealtime();
        if (lastMsCountCallTime == 0) {
            lastMsCountCallTime = gameStartTime;
        }
        var dt = (int) (now - lastMsCountCallTime);
        lastMsCountCallTime = now;
        return dt;
    }

    @Override
    public void AddMenuItem(String name, String imgPath) {
        var item = new QpMenuItem();
        item.imgPath = imgPath;
        item.name = name;
        gameState.menuItems.add(item);
    }

    @Override
    public void ShowMenu() {
        var inter = gameInterface;
        if (inter == null) return;
        final var since = SystemClock.elapsedRealtime();
        int result = inter.showMenu();
        jobWaitedMs += SystemClock.elapsedRealtime() - since;
        if (result != -1) {
            nativeMethods.QSPSelectMenuItem(result);
        }
    }

    @Override
    public void DeleteMenu() {
        gameState.menuItems.clear();
    }

    @Override
    public void Wait(int msecs) {
        jobWaitedMs += Math.max(msecs , 0);
        if (msecs >= 1000) QuestLog.event("Engine" , "WAIT " + msecs + " ms");
        try {
            Thread.sleep(msecs);
        } catch (InterruptedException ex) {
            Log.e(TAG,"Wait failed", ex);
        }
    }

    @Override
    public void ShowWindow(int type, boolean isShow) {
        var inter = gameInterface;
        if (inter != null) {
            var windowType = WindowType.values()[type];
            inter.showWindow(windowType, isShow);
        }
    }

    @Override
    public byte[] GetFileContents(String path) {
        // INCLIB and OPENQST; the engine reports a null result as a load error.
        if (!isAllowedGameFile(path)) return null;
        var data = getFileContents(path);
        if (data != null) return data;
        // Without "all files access" the system refuses to open the file by its path, but the
        // game folder was chosen by the player: read the file through that permission.
        data = readThroughGameFolder(path);
        if (data == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && !Environment.isExternalStorageManager()) {
            filesAccessMissing = true;
        }
        return data;
    }

    @Nullable
    private byte[] readThroughGameFolder(String path) {
        try {
            var normalized = Paths.get(path).normalize().toString();
            var document = DocumentFileCompat.fromFullPath(context , normalized);
            if (document == null || !document.isFile()) return null;
            try (var in = context.getContentResolver().openInputStream(document.getUri());
                 var out = new ByteArrayOutputStream()) {
                if (in == null) return null;
                StreamUtil.copy(in , out);
                QuestLog.event("Engine" , "A file of the game was read through the game folder: "
                        + normalized);
                return out.toByteArray();
            }
        } catch (IOException | RuntimeException ex) {
            Log.w(TAG , "A file of the game could not be read through the game folder" , ex);
            return null;
        }
    }

    @Override
    public void ChangeQuestPath(String path) {
        var current = gameState.gameDir;
        if (current == null) return;
        var target = Paths.get(path).normalize().toString();
        // The engine reports the folder after every load. The folder the player chose stays:
        // a plain File of the same folder cannot be written without "all files access".
        if (target.equals(normalizedPathOf(current))) return;
        var dir = findInGameFolder(target);
        if (dir == null) {
            var plain = DocumentFile.fromFile(new File(target));
            if (!plain.exists()) {
                Log.e(TAG,"InnerGameData directory not found: " + path);
                return;
            }
            dir = plain;
        }
        gameState.gameDir = dir;
        gameContentResolver.setGameDir(dir , context);
    }

    private String normalizedPathOf(DocumentFile dir) {
        return Paths.get(documentWrap(dir).getAbsolutePath(context)).normalize().toString();
    }

    /** The folder at the path, reached from the folder the game was started from. */
    @Nullable
    private DocumentFile findInGameFolder(String target) {
        var root = gameState.saveRootDir;
        if (root == null) return null;
        var rootPath = normalizedPathOf(root);
        if (target.equals(rootPath)) return root;
        if (!target.startsWith(rootPath + "/")) return null;
        var dir = root;
        for (var name : target.substring(rootPath.length() + 1).split("/")) {
            dir = dir.findFile(name);
            if (dir == null || !dir.isDirectory()) return null;
        }
        return dir;
    }

    @Override
    public void OnCallbackException(Throwable error) {
        // The engine goes on after a failed callback (for example a screen refresh while the
        // screen is being recreated). It is logged so that a stale screen can be explained.
        Log.e(TAG , "Exception in a callback of the engine" , error);
        QuestLog.error("Engine" , "A callback threw " + error + "; the engine goes on" , error);
    }

    // endregion LibQpCallbacks
}
