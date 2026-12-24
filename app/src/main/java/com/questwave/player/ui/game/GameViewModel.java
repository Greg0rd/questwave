package com.questwave.player.ui.game;

import static com.questwave.player.helpers.utils.ExecCommandUtil.getExecCommand;
import static com.questwave.player.helpers.utils.ColorUtil.convertRGBAToBGRA;
import static com.questwave.player.helpers.utils.ColorUtil.getHexColor;
import static com.questwave.player.helpers.utils.FileUtil.documentWrap;
import static com.questwave.player.helpers.utils.PathUtil.childDocumentId;
import static com.questwave.player.helpers.utils.PathUtil.getExtension;
import static com.questwave.player.helpers.utils.LinkUtil.browserAddress;
import static com.questwave.player.helpers.utils.PathUtil.normalizeInsideRoot;
import static com.questwave.player.helpers.utils.PathUtil.stripRootPrefix;
import static com.questwave.player.helpers.utils.ThreadUtil.assertNonUiThread;
import static com.questwave.player.helpers.utils.ViewUtil.getFontStyle;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.util.Log;
import android.view.View;
import android.webkit.MimeTypeMap;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.databinding.ObservableBoolean;
import androidx.databinding.ObservableField;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.preference.PreferenceManager;

import com.anggrayudi.storage.file.DocumentFileCompat;
import com.anggrayudi.storage.file.DocumentFileType;

import com.questwave.player.QuestwaveApplication;
import com.questwave.player.R;
import com.questwave.player.helpers.diagnostics.CrashReport;
import com.questwave.player.helpers.diagnostics.QuestLog;
import com.questwave.player.helpers.diagnostics.WebDiagnostics;
import com.questwave.player.helpers.utils.PendingAnswer;
import com.questwave.player.helpers.utils.PendingDialog;
import com.questwave.player.helpers.utils.StringUtil;
import com.questwave.player.model.libQP.GameState;
import com.questwave.player.model.libQP.LibQpProxy;
import com.questwave.player.model.libQP.RefreshInterfaceRequest;
import com.questwave.player.model.libQP.WindowType;
import com.questwave.player.model.service.AudioPlayer;
import com.questwave.player.model.service.GameContentResolver;
import com.questwave.player.model.service.HtmlProcessor;
import com.questwave.player.ui.dialogs.GameDialogType;
import com.questwave.player.ui.settings.SettingsController;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;

public class GameViewModel extends AndroidViewModel implements GameInterface {

    private final String TAG = this.getClass().getSimpleName();

    private final QuestwaveApplication questwaveApplication;
    private final GameContentResolver gameContentResolver;
    private final HtmlProcessor htmlProcessor;
    private LibQpProxy libQpProxy;
    private AudioPlayer audioPlayer;
    private java.util.function.Consumer<String> missingFileListener;
    // Written by the engine thread / main thread, read by the WebView request threads.
    private volatile String fullPathGameDir;
    /** The path of the game folder as the file lookup wants it; it is the same for every file of the game. */
    private record RootPath(String gameDir , String path , Uri uri) {
    }

    private volatile RootPath rootPathCache;
    /** The provider of the device storage, whose documents are named after their paths. */
    private static final String EXTERNAL_STORAGE_PROVIDER =
            "com.android.externalstorage.documents";

    private final PendingAnswer pendingAnswer = new PendingAnswer();

    public ObservableField<GameActivity> gameActivityObservableField =
            new ObservableField<>();
    public ObservableBoolean isActionVisible = new ObservableBoolean();

    public MutableLiveData<String> outputTextObserver = new MutableLiveData<>();
    public MutableLiveData<Integer> outputIntObserver = new MutableLiveData<>();
    public MutableLiveData<Boolean> outputBooleanObserver = new MutableLiveData<>(false);
    /** The dialog the engine waits for, to be shown again if the screen is recreated. */
    public final PendingDialog<DialogFragment> pendingDialog = new PendingDialog<>();

    private final MutableLiveData<SettingsController> controllerObserver = new MutableLiveData<>();
    private final MutableLiveData<String> mainDescLiveData = new MutableLiveData<>();
    private final MutableLiveData<String> varsDescLiveData = new MutableLiveData<>();
    private final MutableLiveData<GameItemRecycler> actionLiveData = new MutableLiveData<>();
    private final MutableLiveData<GameItemRecycler> objectLiveData = new MutableLiveData<>();

    private static final String PAGE_HEAD_TEMPLATE = """
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1">
            <style type="text/css">
              body {
                margin: 0;
                padding: 0.5em;
                color: QSPTEXTCOLOR;
                background-color: QSPBACKCOLOR;
                font-size: QSPFONTSIZE;
                font-family: QSPFONTSTYLE;
              }
              a { color: QSPLINKCOLOR; }
              a:link { color: QSPLINKCOLOR; }
            </style></head>""";

    private static final String PAGE_BODY_TEMPLATE = "<body>REPLACETEXT</body>";
    public volatile String pageTemplate = "";
    public SharedPreferences preferences;
    private volatile boolean showActions = true;

    private final Handler counterHandler = new Handler();

    /** SETTIMER 0 (or a negative value) would run the counter in a tight loop. */
    private static final int MIN_COUNTER_INTERVAL_MS = 20;

    // Written by the QSP thread (SETTIMER), read by the main thread.
    private volatile int counterInterval = 500;

    private long rendererRecoveredAt;

    // True between onResume and onPause of the game screen. The counter must not run (and
    // must not be started by a game or a load that finishes meanwhile) while the app is away.
    private volatile boolean screenActive;

    private final Runnable counterTask = new Runnable() {
        @Override
        public void run() {
            if (!screenActive) return;
            if (libQpProxy != null) {
                libQpProxy.executeCounter();
                counterHandler.postDelayed(this, counterInterval);
            }
        }
    };

    // region Getter/Setter
    public HtmlProcessor getHtmlProcessor() {
        htmlProcessor.setController(getSettingsController());
        return htmlProcessor;
    }

    public AudioPlayer getAudioPlayer() {
        // Also needed by a restored activity whose new view model never called startAudio().
        return questwaveApplication.getAudioPlayer();
    }

    public int getCounterInterval() {
        return counterInterval;
    }

    public boolean isActionsShown() {
        return showActions;
    }

    public void setActionsVisible(boolean visible) {
        showActions = visible;
    }

    /**
     * Fills a newly created view model from an already running game; the engine only
     * reports changes, so the screen would otherwise stay blank until the next one.
     */
    public void showCurrentStateIfEmpty() {
        if (mainDescLiveData.getValue() != null || !gameState().gameRunning) return;
        updatePageTemplate();
        mainDescLiveData.setValue(
                pageTemplate.replace("REPLACETEXT", getHtml(gameState().mainDesc)));
        varsDescLiveData.setValue(
                pageTemplate.replace("REPLACETEXT", getHtml(gameState().varsDesc)));
    }

    public LibQpProxy getLibQspProxy() {
        if (libQpProxy == null) {
            libQpProxy = questwaveApplication.getLibQspProxy();
        }

        libQpProxy.setGameInterface(this);
        return libQpProxy;
    }

    public SettingsController getSettingsController() {
        return SettingsController.newInstance(getApplication());
    }

    SharedPreferences.OnSharedPreferenceChangeListener preferenceChangeListener = (sharedPreferences , key) -> {
        controllerObserver.postValue(getSettingsController());
        updatePageTemplate();
        refreshMainDesc();
        refreshVarsDesc();
        refreshActionsRecycler();
        refreshObjectsRecycler();
    };

    public WebViewClient getWebViewClient() {
        return new GameWebViewClient();
    }

    @SuppressLint("SetJavaScriptEnabled")
    public WebView getDefaultWebClient(WebView view) {
        var webClientSettings = view.getSettings();
        webClientSettings.setAllowFileAccess(true);
        webClientSettings.setAllowContentAccess(false);
        // game pages come from local files only; a page must not load anything from the network
        webClientSettings.setBlockNetworkLoads(true);
        webClientSettings.setJavaScriptEnabled(true);
        webClientSettings.setUseWideViewPort(true);
        view.setOverScrollMode(View.OVER_SCROLL_NEVER);
        view.setWebViewClient(getWebViewClient());
        WebDiagnostics.attach(view);
        return view;
    }

    public LiveData<SettingsController> getControllerObserver() {
        return controllerObserver;
    }

    // The engine thread may still be refreshing after stopLibQsp() cleared libQpProxy,
    // so go through the application-wide proxy. Unlike getLibQspProxy() this does not
    // re-attach this view model as the game interface.
    private GameState gameState() {
        return questwaveApplication.getLibQspProxy().getGameState();
    }

    public int getTextColor() {
        var config = gameState().interfaceConfig;
        if (getSettingsController().isUseGameTextColor && config.fontColor != 0) {
            return convertRGBAToBGRA(config.fontColor);
        } else {
            return getSettingsController().textColor;
        }
    }

    public int getBackgroundColor() {
        var config = gameState().interfaceConfig;
        if (getSettingsController().isUseGameBackgroundColor && config.backColor != 0) {
            return convertRGBAToBGRA(config.backColor);
        } else {
            return getSettingsController().backColor;
        }
    }

    public int getLinkColor() {
        var config = gameState().interfaceConfig;
        if (getSettingsController().isUseGameLinkColor && config.linkColor != 0) {
            return convertRGBAToBGRA(config.linkColor);
        } else {
            return getSettingsController().linkColor;
        }
    }

    public int getFontSize() {
        var config = gameState().interfaceConfig;
        return getSettingsController().isUseGameFont && config.fontSize != 0 ?
                config.fontSize : getSettingsController().fontSize;
    }

    public String getHtml(String str) {
        var config = gameState().interfaceConfig;
        return config.useHtml ?
                getHtmlProcessor().convertQspHtmlToWebViewHtml(str) :
                getHtmlProcessor().convertQspStringToWebViewHtml(str);
    }

    /**
     * @param src image URL reported by game JavaScript, so not to be trusted
     * @return path of the image inside the game folder, or <code>null</code>
     */
    @Nullable
    public String getImageAbsolutePath(String src) {
        if (src == null || !src.startsWith("file:")) {
            WebDiagnostics.imageTap(src , "REJECTED: not a file: address");
            return null;
        }
        var relPath = normalizeInsideRoot(Uri.parse(src).getPath());
        if (relPath == null) {
            WebDiagnostics.imageTap(src , "REJECTED: outside the game folder");
            return null;
        }
        var file = gameContentResolver.getFile(relPath);
        if (file == null) {
            WebDiagnostics.imageTap(src , "FILE NOT FOUND for " + relPath);
            return null;
        }
        var path = file.getAbsolutePath(getApplication());
        WebDiagnostics.imageTap(src , "resolved to " + path);
        return path;
    }

    public LiveData<String> getMainDescObserver () {
        return mainDescLiveData;
    }

    public LiveData<String> getVarsDescObserver () {
        return varsDescLiveData;
    }

    public LiveData<GameItemRecycler> getObjectsObserver () {
        if (objectLiveData.getValue() == null) {
            refreshObjectsRecycler();
        }
        return objectLiveData;
    }

    public LiveData<GameItemRecycler> getActionObserver () {
        if (actionLiveData.getValue() == null) {
            refreshActionsRecycler();
        }
        return actionLiveData;
    }

    @NonNull
    /**
     * The game screen, or <code>null</code> when it is closed (the model clears it in
     * {@link #onCleared()}). The engine thread may still report something at that moment;
     * that must not crash the app, so the callers skip the work.
     */
    @Nullable
    private GameActivity getGameActivity () {
        return gameActivityObservableField.get();
    }

    public void setFullPathGameDir(String fullPathGameDir) {
        this.fullPathGameDir = fullPathGameDir;
        rootPathCache = null;
    }

    // endregion Getter/Setter

    public void updatePageTemplate() {
        var pageHeadTemplate = PAGE_HEAD_TEMPLATE
                .replace("QSPTEXTCOLOR", getHexColor(getTextColor()))
                .replace("QSPBACKCOLOR", getHexColor(getBackgroundColor()))
                .replace("QSPLINKCOLOR", getHexColor(getLinkColor()))
                .replace("QSPFONTSTYLE", getFontStyle(getSettingsController().getTypeface()))
                .replace("QSPFONTSIZE", Integer.toString(getFontSize()));
        pageTemplate = pageHeadTemplate + PAGE_BODY_TEMPLATE;
    }

    private void warnUser(int tab) {
        var activity = getGameActivity();
        if (activity != null) activity.warnUser(tab);
    }

    private void refreshMainDesc() {
        var mainDesc = getHtml(gameState().mainDesc);
        if (!StringUtil.isBlank(mainDesc)) {
            warnUser(GameActivity.TAB_MAIN_DESC_AND_ACTIONS);
        }
        mainDescLiveData.postValue(pageTemplate.replace("REPLACETEXT", mainDesc));
    }

    private void refreshVarsDesc() {
        var varsDesc = getHtml(gameState().varsDesc);
        if (!StringUtil.isBlank(varsDesc)) {
            warnUser(GameActivity.TAB_VARS_DESC);
        }
        varsDescLiveData.postValue(pageTemplate.replace("REPLACETEXT", varsDesc));
    }

    private void refreshActionsRecycler() {
        var actionsRecycler = new GameItemRecycler();
        actionsRecycler.setTypeface(getSettingsController().getTypeface());
        actionsRecycler.setTextSize(getFontSize());
        actionsRecycler.setTextColor(getTextColor());
        actionsRecycler.setLinkTextColor(getLinkColor());
        actionsRecycler.setBackgroundColor(getBackgroundColor());
        var actions = gameState().actions;
        actionsRecycler.setSource(actions);
        actionsRecycler.submitList(actions);
        actionLiveData.postValue(actionsRecycler);
        int count = actionsRecycler.getItemCount();
        isActionVisible.set(showActions && count > 0);
    }

    private void refreshObjectsRecycler() {
        warnUser(GameActivity.TAB_OBJECTS);
        var objectsRecycler = new GameItemRecycler();
        objectsRecycler.setTypeface(getSettingsController().getTypeface());
        objectsRecycler.setTextSize(getFontSize());
        objectsRecycler.setTextColor(getTextColor());
        objectsRecycler.setLinkTextColor(getLinkColor());
        objectsRecycler.setBackgroundColor(getBackgroundColor());
        objectsRecycler.submitList(gameState().objects);
        objectLiveData.postValue(objectsRecycler);
    }

    /** Called by the game screen on resume (true) and on pause (false). */
    public void setScreenActive(boolean active) {
        screenActive = active;
        if (!active) counterHandler.removeCallbacks(counterTask);
    }

    public void setCallback () {
        // Never schedule a second chain: it would run the counter twice as often.
        counterHandler.removeCallbacks(counterTask);
        if (screenActive) counterHandler.postDelayed(counterTask, counterInterval);
    }

    public void removeCallback() {
        counterHandler.removeCallbacks(counterTask);
    }

    public GameViewModel(@NonNull Application application) {
        super(application);
        preferences = PreferenceManager.getDefaultSharedPreferences(application);
        preferences.registerOnSharedPreferenceChangeListener(preferenceChangeListener);
        questwaveApplication = getApplication();
        gameContentResolver = questwaveApplication.getGameContentResolver();
        htmlProcessor = questwaveApplication.getHtmlProcessor();
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        // The screen is gone: do not leave the engine thread waiting for a dialog.
        pendingAnswer.close();
        counterHandler.removeCallbacks(counterTask);
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceChangeListener);
        // What outlives the screen must not keep it: the audio player belongs to the
        // application and the callbacks of this model point back to the activity.
        if (missingFileListener != null) getAudioPlayer().removeMissingFileListener(missingFileListener);
        gameActivityObservableField.set(null);
    }

    public void startAudio () {
        audioPlayer = questwaveApplication.getAudioPlayer();
        audioPlayer.start(getApplication());
    }

    /** Routes "sound not found" reports to the current game screen. */
    public void attachAudioListener() {
        missingFileListener = path -> {
            if (getSettingsController().isUseMusicDebug) {
                showError(getApplication().getString(R.string.notFoundSound) + path);
            }
        };
        getAudioPlayer().setMissingFileListener(missingFileListener);
    }

    public void stopAudio () {
        getAudioPlayer().stop();
        audioPlayer = null;
    }

    public void startLibQsp (com.questwave.player.model.libQP.QspEngine engine) {
        libQpProxy = questwaveApplication.getLibQspProxy();
        libQpProxy.start(engine);
    }

    public void stopLibQsp () {
        libQpProxy.stop();
        libQpProxy.setGameInterface(null);
        libQpProxy = null;
    }

    public class GameWebViewClient extends WebViewClient {
        @Override
        public boolean onRenderProcessGone(WebView view , RenderProcessGoneDetail detail) {
            QuestLog.error("WebView", "Renderer gone, crashed=" + detail.didCrash()
                    + ", priority at exit=" + detail.rendererPriorityAtExit(), null);
            if (QuestLog.isFull()) {
                CrashReport.record(getApplication() ,
                        "WebView renderer gone, crashed=" + detail.didCrash());
            }
            // Returning false closes the whole app, with the unsaved progress. Recreating
            // the activity builds new WebViews and draws the game state again, like a
            // rotation; the engine keeps running in its own thread.
            // Both WebViews report the same loss, so a second call right after the first
            // is part of the same incident. A renderer that dies again soon after the
            // recovery gets the default treatment, so there is no endless loop.
            var now = SystemClock.elapsedRealtime();
            var since = now - rendererRecoveredAt;
            if (rendererRecoveredAt != 0 && since < 2000) return true;
            if (rendererRecoveredAt != 0 && since < 20000) return false;
            var activity = gameActivityObservableField.get();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
            rendererRecoveredAt = now;
            QuestLog.event("WebView", "The screen is recreated to recover from the lost renderer");
            activity.recreate();
            return true;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view , WebResourceRequest request) {
            final var uri = request.getUrl();
            final var scheme = uri.getScheme();
            if (scheme == null) return true;
            switch (scheme.toLowerCase(Locale.ROOT)) {
                case "exec", "exec-b64" -> {
                    var command = getExecCommand(uri);
                    var raw = uri.toString();
                    QuestLog.event("Exec" , "Link tapped: scheme=" + scheme + ", link="
                            + (raw.length() > 160 ? raw.substring(0 , 160) + "..." : raw)
                            + " -> " + (command == null ? "INVALID, ignored"
                            : "command=[" + (command.length() > 300
                            ? command.substring(0 , 300) + "..." : command) + "]"));
                    if (command == null) {
                        Log.w(TAG, "Ignored an invalid exec link: " + uri);
                        return true;
                    }
                    var proxy = libQpProxy;
                    if (proxy == null) return true;
                    // An exec URL contains QSP source code, not HTML. Do not strip
                    // angle-bracket expressions: QSP uses <, > and <> in conditions.
                    proxy.execute(command);
                }
                case "https" , "http" , "file" -> openInBrowser(request);
                default -> Log.w(TAG , "Ignored a link with an unsupported scheme");
            }
            return true;
        }

        private void openInBrowser(@NonNull WebResourceRequest request) {
            var address = browserAddress(request.getUrl().toString());
            if (address == null) {
                Log.w(TAG , "Ignored a link which leads nowhere");
                return;
            }
            // Only on a tap: game scripts must not open the browser by themselves.
            if (!request.hasGesture()) {
                Log.w(TAG , "Ignored a redirect to the web without a tap");
                return;
            }
            var viewLink = new Intent(Intent.ACTION_VIEW , Uri.parse(address));
            viewLink.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                getApplication().startActivity(viewLink);
            } catch (ActivityNotFoundException e) {
                Log.w(TAG , "No application can open the link" , e);
            }
        }

        @Override
        public void onPageStarted(WebView view , String url , Bitmap favicon) {
            super.onPageStarted(view , url , favicon);
            WebDiagnostics.pageStarted(view , url);
        }

        @Override
        public void onPageFinished(WebView view , String url) {
            super.onPageFinished(view , url);
            WebDiagnostics.pageFinished(view , url);
        }

        @Override
        public void onPageCommitVisible(WebView view , String url) {
            super.onPageCommitVisible(view , url);
            WebDiagnostics.pageVisible(view , url);
        }

        @Override
        public void onReceivedError(WebView view , WebResourceRequest request ,
                                    WebResourceError error) {
            super.onReceivedError(view , request , error);
            WebDiagnostics.loadError(view , request , error);
        }

        @Override
        public void onReceivedHttpError(WebView view , WebResourceRequest request ,
                                        WebResourceResponse errorResponse) {
            super.onReceivedHttpError(view , request , errorResponse);
            WebDiagnostics.httpError(view , request , errorResponse);
        }

        @Override
        public void onLoadResource(WebView view , String url) {
            super.onLoadResource(view , url);
            WebDiagnostics.resourceLoading(view , url);
        }

        @Nullable
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view ,
                                                          @NonNull WebResourceRequest request) {
            var uri = request.getUrl();
            var startedAt = SystemClock.elapsedRealtime();
            if (!"file".equalsIgnoreCase(uri.getScheme())) {
                WebDiagnostics.passedThrough(view , request);
                return super.shouldInterceptRequest(view , request);
            }
            var trace = QuestLog.isFull() ? new WebDiagnostics.Trace() : null;
            var response = openGameResource(uri.getPath() , trace);
            if (response != null) {
                if (trace != null) WebDiagnostics.request(view , request , trace , response , startedAt);
                return response;
            }

            if (getSettingsController().isUseImageDebug) {
                showError(getApplication().getString(R.string.notFoundImage) + uri.getPath());
            }
            // Never return null for a file URL: the WebView would then read the path
            // from the device root, outside the game folder.
            var empty = new WebResourceResponse(
                    "text/plain" , "utf-8" , new ByteArrayInputStream(new byte[0]));
            if (trace != null) WebDiagnostics.request(view , request , trace , empty , startedAt);
            return empty;
        }

        @Nullable
        private WebResourceResponse openGameResource(@Nullable String requestPath ,
                                                     @Nullable WebDiagnostics.Trace trace) {
            if (trace != null) trace.requestedPath = requestPath;
            var relPath = normalizeInsideRoot(requestPath);
            if (relPath == null || fullPathGameDir == null) {
                Log.w(TAG , "Rejected a resource path outside the game folder");
                if (trace != null) {
                    trace.outcome = relPath == null
                            ? "REJECTED: path outside the game folder" : "NO GAME FOLDER SET";
                }
                return null;
            }
            // The application context is enough here and does not depend on the screen.
            Context context = getApplication();
            final var gameDirPath = fullPathGameDir;
            var cached = rootPathCache;
            String rootPath;
            Uri rootUri;
            if (cached != null && gameDirPath.equals(cached.gameDir())) {
                rootPath = cached.path();
                rootUri = cached.uri();
            } else {
                var rootDir = DocumentFileCompat.fromFullPath(context , gameDirPath);
                if (rootDir == null) {
                    if (trace != null) trace.outcome = "GAME FOLDER NOT FOUND: " + gameDirPath;
                    return null;
                }
                rootPath = documentWrap(rootDir).getAbsolutePath(context);
                // By default a folder the app can merely see comes back as a plain path,
                // which does not name its documents; ask for the document itself.
                var document = DocumentFileCompat.fromFullPath(
                        context , gameDirPath , DocumentFileType.FOLDER , false , false);
                rootUri = document == null ? null : document.getUri();
                rootPathCache = new RootPath(gameDirPath , rootPath , rootUri);
            }
            relPath = stripRootPrefix(relPath , rootPath);
            if (trace != null) {
                trace.relPath = relPath;
                trace.root = rootPath;
                trace.extension = getExtension(relPath);
            }
            var fullPath = rootPath + "/" + relPath;
            var direct = new File(fullPath);
            var readable = direct.isFile() && direct.canRead();
            var uri = readable ? Uri.fromFile(direct) : documentUri(rootUri , relPath);
            InputStream stream = null;
            var opened = false;
            if (uri != null) {
                try {
                    stream = context.getContentResolver().openInputStream(uri);
                    opened = true;
                } catch (FileNotFoundException | RuntimeException ex) {
                    // no such document: the search below has the last word
                }
            }
            if (trace != null) {
                trace.way = !opened ? "search" : readable ? "file" : "document";
            }
            if (!opened) {
                uri = searchResource(context , fullPath);
                if (uri == null) {
                    Log.e(TAG , "File not found: " + relPath);
                    if (trace != null) trace.outcome = "FILE NOT FOUND";
                    return null;
                }
            }
            var extension = getExtension(relPath);
            var mimeType = extension == null ? null : MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(extension.toLowerCase(Locale.ROOT));
            if (trace != null) trace.mime = mimeType;
            try {
                if (!opened) stream = context.getContentResolver().openInputStream(uri);
                if (trace != null) {
                    trace.outcome = stream == null ? "OPEN GAVE A NULL STREAM" : "OK";
                    if (stream != null) trace.size = sizeOf(stream);
                }
                return new WebResourceResponse(mimeType , null , stream);
            } catch (FileNotFoundException | SecurityException ex) {
                Log.e(TAG , "Cannot open: " + uri , ex);
                if (trace != null) {
                    trace.outcome = "OPEN FAILED: " + ex.getClass().getSimpleName();
                    trace.error = ex;
                }
                return null;
            }
        }

        /**
         * The document of a file of the game, named after its path, so that it is opened
         * without asking the system about any folder on the way. <code>null</code> if the
         * game folder is not reached through the device storage provider.
         */
        @Nullable
        private Uri documentUri(Uri folder , String relPath) {
            if (folder == null || !EXTERNAL_STORAGE_PROVIDER.equals(folder.getAuthority())) {
                return null;
            }
            try {
                var folderId = DocumentsContract.getDocumentId(folder);
                return DocumentsContract.buildDocumentUriUsingTree(
                        folder , childDocumentId(folderId , relPath));
            } catch (RuntimeException ex) {
                return null;
            }
        }

        /** The search from the root of the storage, a query for every folder on the way. */
        @Nullable
        private Uri searchResource(Context context , String fullPath) {
            var file = DocumentFileCompat.fromFullPath(
                    context , fullPath , DocumentFileType.FILE , true);
            return file == null ? null : file.getUri();
        }

        private long sizeOf(InputStream stream) {
            try {
                return stream.available();
            } catch (IOException ex) {
                return -1;
            }
        }
    }

    // region GameInterface
    @Override
    public void refresh(final RefreshInterfaceRequest request) {
        var activity = getGameActivity();
        if (activity == null) return; // the screen is closed, nothing to refresh
        if (request.interfaceConfigChanged) {
            activity.applySettings();
        }
        if (request.interfaceConfigChanged || request.mainDescChanged) {
            updatePageTemplate();
            refreshMainDesc();
        }
        if (request.actionsChanged) {
            refreshActionsRecycler();
        }
        if (request.objectsChanged) {
            refreshObjectsRecycler();
        }
        if (request.interfaceConfigChanged || request.varsDescChanged) {
            updatePageTemplate();
            refreshVarsDesc();
        }
    }

    @Override
    public void onGameStateChanged() {
        var activity = getGameActivity();
        if (activity == null) return;
        activity.runOnUiThread(() -> {
            activity.refreshSaveSlots();
            activity.invalidateOptionsMenu();
        });
    }

    @Override
    public void onSavesChanged() {
        var activity = getGameActivity();
        if (activity == null) return;
        activity.runOnUiThread(activity::refreshSaveSlots);
    }

    @Override
    public void showError(final String message) {
        var activity = getGameActivity();
        if (activity == null) {
            Log.w(TAG , "An error was reported after the game screen was closed: " + message);
            return;
        }
        activity.showSimpleDialog(message , GameDialogType.ERROR_DIALOG);
    }

    @Override
    public void showErrorWithEngineOffer(final String message) {
        var activity = getGameActivity();
        if (activity != null) activity.showEngineOfferDialog(message);
    }

    @Override
    public void showErrorWithFilesAccessOffer(final String message) {
        var activity = getGameActivity();
        if (activity != null) activity.showFilesAccessOfferDialog(message);
    }

    @Override
    public void showPicture(final String pathToImg) {
        var activity = getGameActivity();
        if (activity != null) activity.showSimpleDialog(pathToImg , GameDialogType.IMAGE_DIALOG);
    }

    @Override
    public void showMessage(final String message) {
        assertNonUiThread();

        final var latch = new CountDownLatch(1);
        if (!pendingAnswer.register(latch::countDown)) return;
        var activity = getGameActivity();
        if (activity == null) {
            pendingAnswer.clear();
            return;
        }
        activity.showMessageDialog(message, latch);
        try {
            latch.await();
        } catch (InterruptedException ex) {
            var errorMessage = getApplication().getString(R.string.waitingError);
            showError(errorMessage+"\n"+ex);
        } finally {
            pendingAnswer.clear();
        }
    }

    @Override
    public String showInputDialog(final String prompt) {
        assertNonUiThread();

        final var inputQueue = new ArrayBlockingQueue<String>(1);
        if (!pendingAnswer.register(() -> inputQueue.offer(""))) return "";
        var activity = getGameActivity();
        if (activity == null) {
            pendingAnswer.clear();
            return "";
        }
        activity.showInputDialog(prompt, inputQueue);
        try {
            return inputQueue.take();
        } catch (InterruptedException ex) {
            var errorMessage = getApplication().getString(R.string.waitingInputError);
            showError(errorMessage+"\n"+ex);
            return "";
        } finally {
            pendingAnswer.clear();
        }
    }

    @Override
    public String showExecutorDialog(final String text) {
        assertNonUiThread();

        final var inputQueue = new ArrayBlockingQueue<String>(1);
        if (!pendingAnswer.register(() -> inputQueue.offer(""))) return "";
        var activity = getGameActivity();
        if (activity == null) {
            pendingAnswer.clear();
            return "";
        }
        activity.showExecutorDialog(text, inputQueue);
        try {
            return inputQueue.take();
        } catch (InterruptedException ex) {
            var errorMessage = getApplication().getString(R.string.waitingInputError);
            showError(errorMessage+ex);
            return "";
        } finally {
            pendingAnswer.clear();
        }
    }

    @Override
    public int showMenu() {
        assertNonUiThread();

        final var resultQueue = new ArrayBlockingQueue<Integer>(1);
        final var currentItems = gameState().menuItems;
        final var newItems = new ArrayList<String>();
        for (var item : currentItems) {
            newItems.add(item.name);
        }
        if (!pendingAnswer.register(() -> resultQueue.offer(-1))) return -1;
        var activity = getGameActivity();
        if (activity == null) {
            pendingAnswer.clear();
            return -1;
        }
        activity.showMenuDialog(newItems, resultQueue);
        try {
            return resultQueue.take();
        } catch (InterruptedException ex) {
            var errorMessage = getApplication().getString(R.string.waitingError);
            showError(errorMessage+"\n"+ex);
            return -1;
        } finally {
            pendingAnswer.clear();
        }
    }

    @Override
    public void showLoadGamePopup() {
        var activity = getGameActivity();
        if (activity != null) activity.showSimpleDialog("" , GameDialogType.LOAD_DIALOG);
    }

    @Override
    public void showSaveGamePopup() {
        var activity = getGameActivity();
        if (activity != null) activity.showSavePopup();
    }

    @Override
    public void showWindow(WindowType type, final boolean show) {
        if (type == WindowType.ACTIONS) {
            showActions = show;
            refreshActionsRecycler();
        }
    }

    @Override
    public void setCounterInterval(int millis) {
        counterInterval = Math.max(millis , MIN_COUNTER_INTERVAL_MS);
    }

    @Override
    public void doWithCounterDisabled(Runnable runnable) {
        counterHandler.removeCallbacks(counterTask);
        runnable.run();
        setCallback();
    }
    // endregion GameInterface
}
