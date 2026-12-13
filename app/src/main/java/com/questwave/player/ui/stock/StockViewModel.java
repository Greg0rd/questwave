package com.questwave.player.ui.stock;

import static com.questwave.player.QuestwaveApplication.CHANNEL_INSTALL_GAME;
import static com.questwave.player.QuestwaveApplication.INSTALL_GAME_NOTIFICATION_ID;
import static com.questwave.player.QuestwaveApplication.POST_INSTALL_GAME_NOTIFICATION_ID;
import static com.questwave.player.helpers.utils.DirUtil.doesDirectoryContainGameFiles;
import static com.questwave.player.helpers.utils.FileUtil.copyFile;
import static com.questwave.player.helpers.utils.FileUtil.createFindDFile;
import static com.questwave.player.helpers.utils.FileUtil.createFindDFolder;
import static com.questwave.player.helpers.utils.FileUtil.createFindFolder;
import static com.questwave.player.helpers.utils.FileUtil.documentWrap;
import static com.questwave.player.helpers.utils.FileUtil.findFileOrDirectory;
import static com.questwave.player.helpers.utils.FileUtil.formatFileSize;
import static com.questwave.player.helpers.utils.FileUtil.isWritableDirectory;
import static com.questwave.player.helpers.utils.FileUtil.isWritableFile;
import static com.questwave.player.helpers.utils.PathUtil.normalizeFolderName;
import static com.questwave.player.helpers.utils.PathUtil.removeExtension;
import static com.questwave.player.helpers.utils.XmlUtil.gameInfoToXml;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.DialogInterface;
import android.content.Intent;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationManagerCompat;
import androidx.databinding.ObservableBoolean;
import androidx.databinding.ObservableField;
import androidx.documentfile.provider.DocumentFile;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.anggrayudi.storage.callback.FolderCallback;
import com.anggrayudi.storage.file.DocumentFileUtils;
import com.anggrayudi.storage.file.MimeType;
import com.squareup.picasso.Picasso;

import org.jetbrains.annotations.NotNull;
import com.questwave.player.QuestwaveApplication;
import com.questwave.player.R;
import com.questwave.player.databinding.DialogEditBinding;
import com.questwave.player.model.libQP.QspEngine;
import com.questwave.player.databinding.DialogInstallBinding;
import com.questwave.player.helpers.diagnostics.QuestLog;
import com.questwave.player.dto.stock.InnerGameData;
import com.questwave.player.helpers.repository.LocalGame;
import com.questwave.player.helpers.utils.Io;
import com.questwave.player.model.notify.NotifyBuilder;
import com.questwave.player.model.workers.WorkerBuilder;
import com.questwave.player.ui.dialogs.StockDialogFrags;
import com.questwave.player.ui.dialogs.StockDialogType;
import com.questwave.player.ui.game.GameActivity;
import com.questwave.player.ui.settings.SettingsController;

import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public class StockViewModel extends AndroidViewModel {

    private final String TAG = this.getClass().getSimpleName();
    private static final String GAME_INFO_FILENAME = "gameStockInfo";

    public static final int CODE_PICK_IMAGE_FILE = 300;
    public static final int CODE_PICK_PATH_FILE = 301;
    public static final int CODE_PICK_MOD_FILE = 302;
    public static final int CODE_PICK_DIR_FILE = 303;
    public static final int CODE_PICK_ROOT_FOLDER = 304;

    public ObservableField<StockActivity> activityObservableField =
            new ObservableField<>();

    public ObservableBoolean isHideFAB = new ObservableBoolean();
    /** The small buttons of the + menu are hidden until the + is pressed. */
    public ObservableBoolean isHideFABMenu = new ObservableBoolean(true);
    public ObservableBoolean isSelectFolder = new ObservableBoolean();

    private final LocalGame localGame = new LocalGame();
    // Main thread only: a rescan replaces the contents in one step when its result is ready.
    private final HashMap<String, InnerGameData> gamesMap = new HashMap<>();
    private final ExecutorService scanExecutor = Executors.newSingleThreadExecutor();
    // Set by onCleared(). An installation keeps running after the library screen is closed
    // and calls refreshGameData() when it ends; the executor is already shut down by then.
    private volatile boolean cleared;
    private final AtomicInteger latestScan = new AtomicInteger();
    // Invalidates directory lookups when a newer refresh request arrives.
    private final AtomicInteger latestDirectoryRefresh = new AtomicInteger();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private DocumentFile gamesDir , tempInstallDir, tempImageFile, tempPathFile, tempModFile;

    private DialogInstallBinding installBinding;
    private InnerGameData tempInnerGameData;
    private DialogEditBinding editBinding;
    private SettingsController controller;

    private final MutableLiveData<ArrayList<InnerGameData>> gameDataList;

    public MutableLiveData<Integer> outputIntObserver = new MutableLiveData<>();

    // region Getter/Setter
    public void setController(SettingsController controller) {
        this.controller = controller;
    }

    public void setTempGameData(InnerGameData tempInnerGameData) {
        this.tempInnerGameData = tempInnerGameData;
    }

    public void setTempPathFile(DocumentFile tempPathFile) {
        this.tempPathFile = tempPathFile;
        if (editBinding == null) return;
        editBinding.buttonSelectPath.setText(tempPathFile.getName());
    }

    public void setTempModFile(DocumentFile tempModFile) {
        this.tempModFile = tempModFile;
        if (editBinding == null) return;
        editBinding.buttonSelectMod.setText(tempModFile.getName());
    }

    public void setTempInstallDir(@NonNull DocumentFile tempInstallDir) {
        this.tempInstallDir = tempInstallDir;
        if (installBinding == null) return;
        installBinding.buttonSelectFolder.setText(tempInstallDir.getName());
    }

    public void setTempImageFile(@NonNull DocumentFile tempImageFile) {
        this.tempImageFile = tempImageFile;
        if (installBinding != null) {
            installBinding.buttonSelectIcon.setText(tempImageFile.getName());
            Picasso.get()
                    .load(tempImageFile.getUri())
                    .fit()
                    .into(installBinding.imageView);
        }
        if (editBinding != null) {
            editBinding.buttonSelectIcon.setText(tempImageFile.getName());
            Picasso.get()
                    .load(tempImageFile.getUri())
                    .fit()
                    .into(editBinding.imageView);
        }
    }

    public void setGamesDir(DocumentFile gamesDir) {
        this.gamesDir = gamesDir;
    }

    public void setGameDataList(ArrayList<InnerGameData> innerGameDataArrayList) {
        gameDataList.postValue(innerGameDataArrayList);
    }

    @NotNull
    private StockActivity getStockActivity() {
        var tempStockActivity = activityObservableField.get();
        if (tempStockActivity != null) {
            return tempStockActivity;
        } else {
            throw new NullPointerException();
        }
    }

    /** The games the list currently shows, which may be a search result. */
    @NonNull
    public ArrayList<InnerGameData> getDisplayedGames() {
        var displayed = gameDataList.getValue();
        return displayed == null ? new ArrayList<>() : new ArrayList<>(displayed);
    }

    @Nullable
    public InnerGameData getDisplayedGame(int position) {
        var displayed = gameDataList.getValue();
        if (displayed == null || position < 0 || position >= displayed.size()) return null;
        return displayed.get(position);
    }

    @NonNull
    public ArrayList<InnerGameData> getSortedGames() {
        var unsortedGameData = gamesMap.values();
        var gameData = new ArrayList<>(unsortedGameData);
        if (gameData.size() < 2) return gameData;
        gameData.sort(Comparator.comparing(game -> game.title.toLowerCase(Locale.ROOT)));
        return gameData;
    }

    public LiveData<ArrayList<InnerGameData>> getGameData() {
        return gameDataList;
    }

    public InnerGameData getTempGameData() {
        return tempInnerGameData;
    }

    public HashMap<String, InnerGameData> getGamesMap() {
        return gamesMap;
    }

    public String getGameAuthor() {
        if (tempInnerGameData != null
                && tempInnerGameData.author.length() > 0) {
            return getStockActivity()
                    .getString(R.string.author)
                    .replace("-AUTHOR-" , tempInnerGameData.author);
        } else {
            return "";
        }
    }

    public String getGamePortBy() {
        if (tempInnerGameData != null
                && tempInnerGameData.portedBy.length() > 0) {
            return getStockActivity()
                    .getString(R.string.ported_by)
                    .replace("-PORTED_BY-" , tempInnerGameData.portedBy);
        } else {
            return "";
        }
    }

    public String getGameVersion() {
        if (tempInnerGameData != null
                && tempInnerGameData.version.length() > 0) {
            return getStockActivity()
                    .getString(R.string.version)
                    .replace("-VERSION-" , tempInnerGameData.version);
        } else {
            return "";
        }
    }

    public String getGameType() {
        if (tempInnerGameData != null
                && tempInnerGameData.fileExt.length() > 0) {
            if (tempInnerGameData.fileExt.equals("aqsp")) {
                return getStockActivity()
                        .getString(R.string.fileType)
                        .replace("-TYPE-" , tempInnerGameData.fileExt)
                        + " " + getStockActivity().getString(R.string.experimental);
            }
            return getStockActivity()
                    .getString(R.string.fileType)
                    .replace("-TYPE-" , tempInnerGameData.fileExt);
        } else {
            return "";
        }
    }

    public String getGameSize() {
        if (tempInnerGameData != null && !tempInnerGameData.getFileSize().isEmpty()) {
            return getStockActivity()
                    .getString(R.string.fileSize)
                    .replace("-SIZE-" , tempInnerGameData.getFileSize());
        } else {
            return "";
        }
    }

    public String getGamePubData() {
        if (tempInnerGameData != null &&
                tempInnerGameData.pubDate.length() > 0) {
            return getStockActivity()
                    .getString(R.string.pub_data)
                    .replace("-PUB_DATA-" , tempInnerGameData.pubDate);
        } else {
            return "";
        }
    }

    public String getGameModData() {
        if (tempInnerGameData != null
                && tempInnerGameData.modDate.length() > 0) {
            return getStockActivity()
                    .getString(R.string.mod_data)
                    .replace("-MOD_DATA-" , tempInnerGameData.modDate);
        } else {
            return "";
        }
    }

    public SettingsController getSettingsController() {
        return SettingsController.newInstance(getApplication());
    }

    public boolean isGamePossiblyDownload() {
        return !isGameInstalled() && isHasRemoteUrl();
    }

    public boolean isGameInstalled() {
        if (tempInnerGameData == null || !tempInnerGameData.isInstalled()) {
            return false;
        }
        // This is called by the data binding of the game card on the main thread, several
        // times per frame. The folder scan has already listed the game files off the main
        // thread, so use that result: asking the provider again took 1-2 seconds per bind.
        var files = tempInnerGameData.gameFiles;
        if (files != null) {
            return !files.isEmpty();
        }
        return doesDirectoryContainGameFiles(tempInnerGameData.gameDir);
    }

    public boolean isHasRemoteUrl() {
        return tempInnerGameData != null && tempInnerGameData.hasRemoteUrl();
    }

    public boolean isModsDirExist() {
        return findFileOrDirectory(tempInnerGameData.gameDir , "mods") != null;
    }
    // endregion Getter/Setter

    public StockViewModel(@NonNull Application application) {
        super(application);
        gameDataList = new MutableLiveData<>();
    }

    // region Dialog
    private StockDialogFrags dialogFragments = new StockDialogFrags();

    /** What was chosen in an earlier dialog must never reach the next one. */
    private void clearTempSelections() {
        tempInstallDir = null;
        tempImageFile = null;
        tempPathFile = null;
        tempModFile = null;
    }

    public void showDialogInstall() {
        clearTempSelections();
        dialogFragments.setDialogType(StockDialogType.INSTALL_DIALOG);
        var binding = formingInstallView();
        dialogFragments.setInstallBinding(binding);
        dialogFragments.setOnReleased(() -> {
            if (installBinding == binding) installBinding = null;
        });
        dialogFragments.onCancel(new DialogInterface() {
            @Override
            public void cancel() {
                isHideFAB.set(false);
            }

            @Override
            public void dismiss() {
            }
        });
        getStockActivity()
                .showDialogFragment(dialogFragments , StockDialogType.INSTALL_DIALOG);
        isHideFAB.set(true);
    }

    public void showDialogEdit() {
        clearTempSelections();
        dialogFragments = new StockDialogFrags();
        dialogFragments.setDialogType(StockDialogType.EDIT_DIALOG);
        var binding = formingEditView();
        dialogFragments.setEditBinding(binding);
        dialogFragments.setOnReleased(() -> {
            if (editBinding == binding) editBinding = null;
        });
        dialogFragments.onCancel(new DialogInterface() {
            @Override
            public void cancel() {
                isHideFAB.set(false);
            }
            @Override
            public void dismiss() {
            }
        });
        getStockActivity()
                .showDialogFragment(dialogFragments , StockDialogType.EDIT_DIALOG);
        isHideFAB.set(true);
    }

    public void createInstallIntent() {
        if (installBinding == null) return;
        if (tempInstallDir != null && tempInstallDir.getName() != null) {
            var gameData = new InnerGameData();
            gameData.id = removeExtension(tempInstallDir.getName());
            var installTextTitle = installBinding.ET0.getEditText();
            if (installTextTitle != null) {
                gameData.title = installTextTitle.getText().toString().isEmpty()
                        ? removeExtension(tempInstallDir.getName())
                        : installTextTitle.getText().toString();
            }
            var installTextAuthor = installBinding.ET1.getEditText();
            if (installTextAuthor != null) {
                gameData.author = installTextAuthor.getText().toString().isEmpty()
                        ? null
                        : installTextAuthor.getText().toString();
            }
            var installTextVersion = installBinding.ET2.getEditText();
            if (installTextVersion != null) {
                gameData.version = installTextVersion.getText().toString().isEmpty()
                        ? null
                        : installTextVersion.getText().toString();
            }
            gameData.icon = (tempImageFile == null ? null : tempImageFile.getUri().toString());
            doInstallGame(tempInstallDir , gameData);
            clearTempSelections();
            isSelectFolder.set(false);
            dialogFragments.dismiss();
        }
    }

    public void createEditIntent() {
        if (editBinding == null) return;
        try {
            var editTextTitle = editBinding.ET0.getEditText();
            if (editTextTitle != null) {
                // Typed text is kept as typed: a title such as "Project 2.5" has no extension.
                var typedTitle = editTextTitle.getText().toString();
                if (!typedTitle.isEmpty()) tempInnerGameData.title = typedTitle;
            }
            var editTextAuthor = editBinding.ET1.getEditText();
            if (editTextAuthor != null) {
                var typedAuthor = editTextAuthor.getText().toString();
                if (!typedAuthor.isEmpty()) tempInnerGameData.author = typedAuthor;
            }
            var editTextVersion = editBinding.ET2.getEditText();
            if (editTextVersion != null) {
                // A blank field keeps the version as it was; the text of the view itself
                // (toString()) is never empty, and removeExtension() would cut "1.2" to "1".
                var versionText = editTextVersion.getText().toString().trim();
                if (!versionText.isEmpty()) {
                    tempInnerGameData.version = versionText;
                }
            }
            if (tempImageFile != null) tempInnerGameData.icon = tempImageFile.getUri().toString();
            // The changes are written at once. Calculating the size of a big game can take
            // minutes, so when it is missing it is added with a second write afterwards.
            // Copies of the dialog state are used because the fields may be replaced if
            // another dialog is opened meanwhile.
            final var data = tempInnerGameData;
            final var pathFile = tempPathFile;
            final var modFile = tempModFile;
            clearTempSelections();
            try {
                writeGameInfo(data , data.gameDir);
            } catch (RuntimeException ex) {
                Log.e(TAG , "Saving the game info failed" , ex);
                getStockActivity().showErrorDialog(
                        getStockActivity().getString(R.string.error) + ": " + ex);
            }
            if (pathFile != null || modFile != null) {
                // Copying a large patch or mod must not block the screen.
                var activity = getStockActivity();
                Io.FILES.execute(() -> {
                    try {
                        if (pathFile != null) {
                            copyFile(activity , pathFile , data.gameDir);
                        }
                        if (modFile != null) {
                            var modsDir = findFileOrDirectory(data.gameDir , "mods");
                            if (modsDir == null) throw new IllegalStateException("no mods folder");
                            copyFile(activity , modFile , modsDir);
                        }
                    } catch (RuntimeException ex) {
                        Log.e(TAG , "Copying the patch or mod failed" , ex);
                        mainHandler.post(() -> {
                            var current = activityObservableField.get();
                            if (current != null) {
                                current.showErrorDialog(
                                        current.getString(R.string.error) + ": " + ex);
                            }
                        });
                    }
                    mainHandler.post(this::refreshIntGamesDirectory);
                });
            }
            refreshIntGamesDirectory();
            if (data.fileSize == null || data.fileSize.isEmpty()) {
                withDirSize(data.gameDir , size -> {
                    if (size == null) return;
                    data.fileSize = formatFileSize(size , controller.binaryPrefixes);
                    try {
                        writeGameInfo(data , data.gameDir);
                        refreshIntGamesDirectory();
                    } catch (RuntimeException ex) {
                        Log.e(TAG , "Saving the game size failed" , ex);
                    }
                });
            }
            isHideFAB.set(false);
            dialogFragments.dismiss();
        } catch (NullPointerException ex) {
            var message = getStockActivity().getString(R.string.error)+": "+ex;
            getStockActivity().showErrorDialog(message);
        }
    }

    /** The engine the selected game runs on; a missing value means the default one. */
    @NonNull
    public QspEngine getGameEngine() {
        return tempInnerGameData == null
                ? QspEngine.DEFAULT : QspEngine.fromId(tempInnerGameData.engine);
    }

    /**
     * Stores the engine choice of the selected game in its info file at once. Only a
     * non-default engine is written, so other players' info files stay as they were.
     */
    public void setGameEngine(@NonNull QspEngine engine) {
        var data = tempInnerGameData;
        if (data == null || data.gameDir == null) return;
        var value = engine == QspEngine.DEFAULT ? "" : engine.id();
        if (value.equals(data.engine == null ? "" : data.engine)) return;
        data.engine = value;
        try {
            writeGameInfo(data , data.gameDir);
        } catch (RuntimeException ex) {
            Log.e(TAG , "Saving the game engine failed" , ex);
            getStockActivity().showErrorDialog(
                    getStockActivity().getString(R.string.error) + ": " + ex);
            return;
        }
        QuestLog.event("Engine" , "Engine of '" + data.title + "' set to " + engine.version());
        refreshIntGamesDirectory();
    }

    public void playGame() {
        var intent = new Intent(getStockActivity() , GameActivity.class);
        intent.putExtra("gameId" , tempInnerGameData.id);
        intent.putExtra("gameTitle" , tempInnerGameData.title);
        intent.putExtra("gameEngine" , QspEngine.fromId(tempInnerGameData.engine).id());
        var tempDir = documentWrap(tempInnerGameData.gameDir);
        intent.putExtra("gameDirUri" , tempDir.getAbsolutePath(getStockActivity()));
        var gameFileCount = tempInnerGameData.gameFiles.size();
        switch (gameFileCount) {
            case 0 -> {
                var message = getStockActivity().getString(R.string.gameFolderEmpty);
                getStockActivity().showErrorDialog(message);
            }
            case 1 -> {
                var tempFile = documentWrap(tempInnerGameData.gameFiles.get(0));
                intent.putExtra("gameFileUri" ,  tempFile.getAbsolutePath(getStockActivity()));
                getStockActivity().startGameActivity(intent);
            }
            default -> {
                // Always a fresh LiveData: a reused one would hand the previous choice
                // to the new observer at once.
                outputIntObserver = new MutableLiveData<>();
                var names = new ArrayList<String>();
                for (var file : tempInnerGameData.gameFiles) {
                    names.add(file.getName());
                }
                var dialogFragments = new StockDialogFrags();
                dialogFragments.setDialogType(StockDialogType.SELECT_DIALOG);
                dialogFragments.setNames(names);
                getStockActivity()
                        .showDialogFragment(dialogFragments , StockDialogType.SELECT_DIALOG);
                var selection = outputIntObserver;
                selection.observeForever(new Observer<>() {
                    @Override
                    public void onChanged(Integer integer) {
                        selection.removeObserver(this);
                        if (integer == null || integer < 0
                                || integer >= tempInnerGameData.gameFiles.size()) return;
                        var tempFile = documentWrap(tempInnerGameData.gameFiles.get(integer));
                        intent.putExtra("gameFileUri" , tempFile.getAbsolutePath(getStockActivity()));
                        getStockActivity().startGameActivity(intent);
                    }
                });
            }
        }
    }

    public void sendIntent(@NonNull View view) {
        int id = view.getId();
        if (id == R.id.buttonSelectFolder) {
            getStockActivity()
                    .showDirPickerDialog(CODE_PICK_DIR_FILE);
        } else if (id == R.id.buttonSelectIcon) {
            getStockActivity()
                    .showFilePickerActivity(CODE_PICK_IMAGE_FILE , new String[]{"image/png" , "image/jpeg"});
        } else if (id == R.id.buttonSelectPath) {
            getStockActivity()
                    .showFilePickerActivity(CODE_PICK_PATH_FILE , new String[]{"application/octet-stream"});
        } else if (id == R.id.buttonSelectMod) {
            getStockActivity()
                    .showFilePickerActivity(CODE_PICK_MOD_FILE , new String[]{"application/octet-stream"});
        }
    }

    @NonNull
    private DialogInstallBinding formingInstallView() {
        var binding = DialogInstallBinding.inflate(LayoutInflater.from(getStockActivity()));
        installBinding = binding;
        binding.setStockVM(this);
        binding.buttonSelectFolder.setOnClickListener(v ->
                sendIntent(binding.buttonSelectFolder));
        binding.buttonSelectIcon.setOnClickListener(v ->
                sendIntent(binding.buttonSelectIcon));
        binding.copyBT.setOnClickListener(v ->
                createInstallIntent());
        return binding;
    }

    @NonNull
    private DialogEditBinding formingEditView() {
        editBinding =
                DialogEditBinding.inflate(LayoutInflater.from(getStockActivity()));
        editBinding.setStockVM(this);

        if (!tempInnerGameData.icon.isEmpty()) {
            Picasso.get()
                    .load(tempInnerGameData.icon)
                    .fit()
                    .into(editBinding.imageView);
        }

        editBinding.buttonSelectPath.setOnClickListener(this::sendIntent);
        editBinding.buttonSelectMod.setOnClickListener(this::sendIntent);
        editBinding.buttonSelectIcon.setOnClickListener(this::sendIntent);
        editBinding.editBT.setOnClickListener(v -> createEditIntent());
        return editBinding;
    }
    // endregion Dialog

    // region Game install
    @SuppressLint("MissingPermission")
    private void doInstallGame(DocumentFile gameFile , InnerGameData innerGameData) {
        final var installStartedAt = android.os.SystemClock.elapsedRealtime();
        final var wantedName = normalizeFolderName(innerGameData.title);
        final var existedBefore = gamesDir != null && gamesDir.findFile(wantedName) != null;
        var gameDir = createFindDFolder(gamesDir , wantedName);
        QuestLog.event("Install" , "Start: source folder '" + gameFile.getName()
                + "', title '" + innerGameData.title + "', folder prepared as '" + wantedName
                + "' (existed before: " + existedBefore + ")");
        if (!isWritableDirectory(gameDir)) {
            QuestLog.error("Install" , "The games folder is not writable, nothing was copied" , null);
            var message = getStockActivity().getString(R.string.gamesFolderError);
            getStockActivity().showErrorDialog(message);
            return;
        }

        var activity = getStockActivity();
        var builder = new NotifyBuilder(activity , CHANNEL_INSTALL_GAME);
        var notificationManager = NotificationManagerCompat.from(activity);

        isHideFAB.set(false);

        builder.setTitleNotify(activity.getString(R.string.titleCopyNotify));
        builder.setTextNotify(activity.getString(R.string.bodyCopyNotify));
        notificationManager.notify(INSTALL_GAME_NOTIFICATION_ID , builder.buildStandardNotification());

        // The size calculation and the copy run independently. Keep the result until
        // metadata has been written, so a slow size calculation cannot leave stale XML.
        var installedDir = new DocumentFile[1];
        var metadataWritten = new boolean[1];
        var failureReported = new java.util.concurrent.atomic.AtomicBoolean(false);

        Consumer<String> reportFailure = reason -> mainHandler.post(() -> {
            notificationManager.cancel(INSTALL_GAME_NOTIFICATION_ID);
            if (failureReported.compareAndSet(false , true)) {
                Log.e(TAG , "Game installation failed: " + reason);
                QuestLog.error("Install" , "FAILED after "
                        + (android.os.SystemClock.elapsedRealtime() - installStartedAt)
                        + " ms: " + reason + " (title '" + innerGameData.title + "')" , null);
                var currentActivity = activityObservableField.get();
                if (currentActivity != null) {
                    if ("NO_GAME_FILES".equals(reason)) {
                        currentActivity.showErrorDialog(
                                currentActivity.getString(R.string.noGameFilesError));
                    } else {
                        var message = currentActivity.getString(R.string.installError)
                                .replace("-GAMENAME-" , innerGameData.title);
                        currentActivity.showErrorDialog(message);
                    }
                }
            }
            refreshGameData();
        });

        try {
            withDirSize(gameFile , size -> {
                if (size == null) return;
                innerGameData.fileSize = formatFileSize(size , controller.binaryPrefixes);
                QuestLog.event("Install" , "Source size: " + innerGameData.fileSize);
                if (metadataWritten[0] && installedDir[0] != null) {
                    writeGameInfo(innerGameData , installedDir[0]);
                }
            });
        } catch (RuntimeException ex) {
            // Size is optional metadata. A failed calculation must not block installation.
            Log.w(TAG , "Could not calculate installed game size" , ex);
        }

        var folderCallback = new FolderCallback() {
            @Override
            public void onFailed(ErrorCode errorCode) {
                reportFailure.accept(errorCode.name());
            }

            @Override
            public void onCompleted(Result result) {
                if (!result.getSuccess()) {
                    reportFailure.accept("COPY_FAILED");
                    return;
                }

                // DocumentFile providers can be slow. Validate the copied game folder away
                // from the UI thread before marking it as installed.
                try {
                    Io.FILES.execute(() -> {
                        logCopyResult(result.getFolder() , gameDir , wantedName , installStartedAt);
                        final boolean containsGameFiles;
                        try {
                            containsGameFiles = doesDirectoryContainGameFiles(result.getFolder());
                        } catch (RuntimeException ex) {
                            Log.e(TAG , "Could not validate copied game files" , ex);
                            reportFailure.accept("VALIDATION_FAILED");
                            return;
                        }

                        QuestLog.event("Install" , "Validation: game files found = " + containsGameFiles);
                        mainHandler.post(() -> {
                            if (failureReported.get()) return;
                            if (!containsGameFiles) {
                                reportFailure.accept("NO_GAME_FILES");
                                return;
                            }

                            notificationManager.cancel(INSTALL_GAME_NOTIFICATION_ID);
                            installedDir[0] = result.getFolder();
                            writeGameInfo(innerGameData , installedDir[0]);
                            metadataWritten[0] = true;

                            builder.setTitleNotify(activity.getString(R.string.titleNotify));
                            var gameName = activity.getString(R.string.bodyCopiedNotify)
                                    .replace("-GAMENAME-" , innerGameData.title);
                            builder.setTextNotify(gameName);
                            notificationManager.notify(
                                    POST_INSTALL_GAME_NOTIFICATION_ID ,
                                    builder.buildStandardNotification()
                            );
                            QuestLog.event("Install" , "Done in "
                                    + (android.os.SystemClock.elapsedRealtime() - installStartedAt)
                                    + " ms: '" + installedDir[0].getName() + "'");
                            refreshGameData();
                        });
                    });
                } catch (RuntimeException ex) {
                    Log.e(TAG , "Could not schedule game folder validation" , ex);
                    reportFailure.accept("VALIDATION_FAILED");
                }
            }
        };

        try {
            Io.FILES.execute(() -> {
                try {
                    DocumentFileUtils.copyFolderTo(
                            gameFile , getApplication() , gamesDir ,
                            false , null , folderCallback);
                } catch (RuntimeException ex) {
                    Log.e(TAG , "Game folder copy failed" , ex);
                    reportFailure.accept(ex.getClass().getSimpleName());
                }
            });
        } catch (RuntimeException ex) {
            Log.e(TAG , "Could not schedule game folder copy" , ex);
            reportFailure.accept(ex.getClass().getSimpleName());
        }
    }

    /**
     * Diagnostics: where the copy landed compared to the folder that was prepared for it.
     * A different name means an extra empty folder or a "(1)" duplicate stays in the library.
     */
    private void logCopyResult(@Nullable DocumentFile copied , @Nullable DocumentFile prepared ,
                               String wantedName , long startedAt) {
        try {
            var copiedName = copied == null ? null : copied.getName();
            var preparedName = prepared == null ? null : prepared.getName();
            var sb = new StringBuilder("Copy finished in ")
                    .append(android.os.SystemClock.elapsedRealtime() - startedAt)
                    .append(" ms: copied into '").append(copiedName)
                    .append("', prepared folder '").append(preparedName).append('\'');
            var sameFolder = copied != null && prepared != null
                    && copied.getUri().equals(prepared.getUri());
            if (!sameFolder && prepared != null) {
                var children = prepared.listFiles();
                sb.append("; the prepared folder is not the copy and contains ")
                        .append(children.length).append(" item(s)");
            }
            if (copiedName != null && copiedName.matches(".* \\(\\d+\\)$")) {
                sb.append("; the name looks like a duplicate: '").append(wantedName)
                        .append("' was taken");
            }
            QuestLog.event("Install" , sb.toString());
        } catch (RuntimeException ex) {
            QuestLog.error("Install" , "Cannot describe the copy result" , ex);
        }
    }

    public void writeGameInfo(InnerGameData innerGameData , DocumentFile gameDir) {
        var infoFile = findFileOrDirectory(gameDir , GAME_INFO_FILENAME);
        if (infoFile == null) {
            infoFile = createFindDFile(gameDir , MimeType.TEXT , GAME_INFO_FILENAME);
        }
        if (!isWritableFile(infoFile)) {
            var message = getStockActivity().getString(R.string.infoFileNotWritable);
            getStockActivity().showErrorDialog(message);
            return;
        }
        // "wt" truncates the file; plain "w" may leave the tail of a longer old content.
        try (var out = getStockActivity().getContentResolver()
                .openOutputStream(infoFile.getUri() , "wt");
             var writer = new OutputStreamWriter(out , java.nio.charset.StandardCharsets.UTF_8)) {
            writer.write(gameInfoToXml(innerGameData));
        } catch (Exception ex) {
            Log.d(TAG , "ERROR: " , ex);
            var message = getStockActivity().getString(R.string.infoFileWriteError);
            getStockActivity().showErrorDialog(message);
        }
    }

    private LiveData<Long> calculateSizeDir(DocumentFile srcDir) {
        var installer = new WorkerBuilder(getStockActivity());
        return installer.calculateDirSize(srcDir);
    }

    /**
     * Calls {@code onResult} once on the main thread with the size of the folder, or with
     * null if it could not be calculated; the observer is removed afterwards.
     */
    private void withDirSize(DocumentFile dir , Consumer<Long> onResult) {
        var sizeData = calculateSizeDir(dir);
        sizeData.observeForever(new Observer<>() {
            @Override
            public void onChanged(Long size) {
                sizeData.removeObserver(this);
                onResult.accept(size);
            }
        });
    }
    // endregion Game install

    // region Refresh
    private static final class GamesDirectoryResult {
        @Nullable
        final DocumentFile directory;
        final int errorMessageRes;

        GamesDirectoryResult(@Nullable DocumentFile directory , int errorMessageRes) {
            this.directory = directory;
            this.errorMessageRes = errorMessageRes;
        }
    }

    /**
     * Resolves and validates the games directory. This method performs filesystem and
     * DocumentFile provider operations and must only be called from a background thread.
     */
    private GamesDirectoryResult prepareGamesDirectory() {
        try {
            var rootDir = ((QuestwaveApplication) getApplication()).getCustomRootDir();
            if (rootDir != null) {
                var tempGameDir = createFindDFolder(rootDir , "games");
                if (!isWritableDirectory(tempGameDir)) {
                    return new GamesDirectoryResult(null , R.string.gamesFolderError);
                }
                return new GamesDirectoryResult(tempGameDir , 0);
            }

            var intFilesDir = getApplication().getExternalFilesDir(null);
            if (intFilesDir == null) {
                return new GamesDirectoryResult(null , R.string.interFolderError);
            }

            var tempGameDir = createFindFolder(intFilesDir , "games");
            if (!isWritableDirectory(tempGameDir)) {
                return new GamesDirectoryResult(null , R.string.gamesFolderError);
            }
            return new GamesDirectoryResult(DocumentFile.fromFile(tempGameDir) , 0);
        } catch (RuntimeException ex) {
            Log.e(TAG , "Failed to prepare the games directory" , ex);
            return new GamesDirectoryResult(null , R.string.gamesFolderError);
        }
    }

    public void refreshIntGamesDirectory() {
        // Restoring a custom root can read SharedPreferences, and the directory helpers
        // query/list/create files. Keep all of that work off the main thread.
        var refresh = latestDirectoryRefresh.incrementAndGet();
        runScan(() -> {
            var result = prepareGamesDirectory();
            mainHandler.post(() -> {
                if (refresh != latestDirectoryRefresh.get()) return;

                var activity = activityObservableField.get();
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

                if (result.directory == null) {
                    activity.showErrorDialog(activity.getString(result.errorMessageRes));
                    return;
                }

                setGamesDir(result.directory);
                refreshGameData();
            });
        });
    }

    /** Runs a scan in the background, unless the screen is gone and the executor is shut down. */
    private void runScan(@NonNull Runnable task) {
        if (cleared) return;
        try {
            scanExecutor.execute(task);
        } catch (RejectedExecutionException ex) {
            Log.w(TAG , "A scan was skipped: the library screen was closed");
            com.questwave.player.helpers.diagnostics.QuestLog.event("Stock" ,
                    "A scan was skipped: the library screen was closed");
        }
    }

    public void refreshGameData() {
        var activity = activityObservableField.get();
        var dir = gamesDir;
        if (activity == null || dir == null) return;

        var scan = latestScan.incrementAndGet();
        runScan(() -> {
            if (scan != latestScan.get()) return;
            try {
                // The folder is the key. Two folders with the same id (a copy of a game, two
                // versions) are two games; merging them showed the data of one with the
                // folder of the other.
                var found = new HashMap<String, InnerGameData>();
                for (var localGameData : localGame.getGames(activity , dir)) {
                    var key = localGameData.folderKey();
                    found.put(key != null ? key : localGameData.id , localGameData);
                }
                mainHandler.post(() -> publishGames(scan , found));
            } catch (RuntimeException ex) {
                // Keep showing the previous list.
                Log.e(TAG , "Failed to read the games folder" , ex);
            }
        });
    }

    private void publishGames(int scan , HashMap<String, InnerGameData> found) {
        if (scan != latestScan.get()) return;
        gamesMap.clear();
        gamesMap.putAll(found);
        var installed = new ArrayList<InnerGameData>();
        for (var data : getSortedGames()) {
            if (data.isInstalled()) {
                installed.add(data);
            }
        }
        gameDataList.setValue(installed);
    }

    @Override
    protected void onCleared() {
        cleared = true;
        scanExecutor.shutdown();
        mainHandler.removeCallbacksAndMessages(null);
        // Do not keep the closed screen alive through a running installation.
        activityObservableField.set(null);
    }
    // endregion Refresh
}

