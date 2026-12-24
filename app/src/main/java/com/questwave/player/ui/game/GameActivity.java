package com.questwave.player.ui.game;

import static com.questwave.player.helpers.utils.FileUtil.createFindDFile;
import static com.questwave.player.helpers.utils.FileUtil.createFindDFolder;
import static com.questwave.player.helpers.utils.FileUtil.documentWrap;
import static com.questwave.player.helpers.utils.ThreadUtil.isMainThread;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.documentfile.provider.DocumentFile;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;

import com.anggrayudi.storage.SimpleStorageHelper;
import com.anggrayudi.storage.file.DocumentFileCompat;
import com.anggrayudi.storage.file.DocumentFileType;
import com.anggrayudi.storage.file.MimeType;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.textfield.TextInputLayout;

import org.jetbrains.annotations.Contract;
import com.questwave.player.R;
import com.questwave.player.databinding.ActivityGameBinding;
import com.questwave.player.helpers.diagnostics.QuestLog;
import com.questwave.player.helpers.utils.AppLocaleUtil;
import com.questwave.player.model.libQP.LibQpProxy;
import com.questwave.player.model.service.AudioPlayer;
import com.questwave.player.ui.dialogs.GameDialogFrags;
import com.questwave.player.ui.dialogs.GameDialogType;
import com.questwave.player.ui.dialogs.GamePatternDialogFrags;
import com.questwave.player.ui.settings.SettingsActivity;
import com.questwave.player.ui.settings.SettingsController;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStreamReader;
import com.questwave.player.helpers.utils.Io;
import com.questwave.player.helpers.utils.WindowInsetsUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.function.Supplier;

public class GameActivity extends AppCompatActivity implements
        GamePatternDialogFrags.GamePatternDialogList {

    private final String TAG = this.getClass().getSimpleName();

    private static final int MAX_SAVE_SLOTS = 6;
    /**
     * The autosave lives next to the slots, in the same "saves" folder, but under a name no
     * slot uses, so other players and the game itself never mistake it for slot 7.
     */
    private static final String AUTOSAVE_FILENAME = "autosave.sav";
    private static final String STATE_AUTOSAVE = "savedAutosave";
    public static final int TAB_MAIN_DESC_AND_ACTIONS = 0;
    public static final int TAB_OBJECTS = 1;
    public static final int TAB_VARS_DESC = 2;
    private static final int LOAD = 0;
    private static final int SAVE = 1;

    private SettingsController settingsController;
    private int activeTab;

    private ActionBar actionBar;
    private Menu mainMenu;
    private NavController navController;
    private BottomNavigationView navigationView;

    private LibQpProxy libQpProxy;
    private AudioPlayer audioPlayer;

    private int slotAction = 0;
    private GameViewModel gameViewModel;
    private ActivityGameBinding activityGameBinding;
    private final SimpleStorageHelper storageHelper = new SimpleStorageHelper(this);
    private ActivityResultLauncher<Intent> saveResultLaunch;
    private View mDecorView;

    public SettingsController getSettingsController() {
        return settingsController;
    }

    @Nullable
    private FragmentManager getFragManager() {
        var fragmentManager = getSupportFragmentManager();
        if (fragmentManager.isDestroyed()) {
            return null;
        } else {
            return fragmentManager;
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        activityGameBinding = ActivityGameBinding.inflate(getLayoutInflater());
        gameViewModel = new ViewModelProvider(this).get(GameViewModel.class);
        gameViewModel.gameActivityObservableField.set(this);
        settingsController = gameViewModel.getSettingsController();

        // A restored activity without a running engine means the process was killed. The
        // game is brought back from the autosave, which was requested when the screen
        // stopped; without one there is nothing to show, so go back to the list.
        final var processRestored = savedInstanceState != null
                && !gameViewModel.getLibQspProxy().isStarted();
        if (processRestored && !savedInstanceState.getBoolean(STATE_AUTOSAVE, false)) {
            QuestLog.event("Autosave", "The process was recreated, no autosave was requested");
            Toast.makeText(this, R.string.gameClosedBySystem, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Prevent jumping of the player on devices with cutout
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }

        mDecorView = getWindow().getDecorView();
        if (settingsController.isUseImmersiveMode) {
            hideSystemUI();
        } else {
            showSystemUI();
        }

        // Targeting Android 15+ makes every window edge-to-edge, so the bars of this screen
        // keep clear of the system bars by their own insets (the colours stay the same).
        WindowInsetsUtil.enableEdgeToEdge(this);
        setContentView(activityGameBinding.getRoot());
        WindowInsetsUtil.applyGameScreenInsets(activityGameBinding.appBarLayout,
                activityGameBinding.gameFragHost, activityGameBinding.bottomNavigationView,
                () -> settingsController != null && settingsController.isUseImmersiveMode);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        var navFragment = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.gameFragHost);
        if (navFragment != null) {
            navController = navFragment.getNavController();
        }
        // Back always asks whether to close the game.
        getOnBackPressedDispatcher().addCallback(this , new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                promptCloseGame();
            }
        });

        navigationView = activityGameBinding.bottomNavigationView;
        navigationView.setOnItemSelectedListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.menu_mainDesc) {
                setActiveTab(TAB_MAIN_DESC_AND_ACTIONS);
            } else if (itemId == R.id.menu_varsDesc) {
                setActiveTab(TAB_VARS_DESC);
            } else if (itemId == R.id.menu_inventory) {
                setActiveTab(TAB_OBJECTS);
            }
            return true;
        });

        saveResultLaunch = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    Uri uri;
                    Intent data = result.getData();
                    if (result.getResultCode() == RESULT_OK) {
                        switch (slotAction) {
                            case LOAD -> {
                                if (data != null) {
                                    uri = data.getData();
                                    gameViewModel.doWithCounterDisabled(() ->
                                            libQpProxy.loadGameState(uri));
                                }
                            }
                            case SAVE -> {
                                if (data != null) {
                                    uri = data.getData();
                                    libQpProxy.saveGameState(uri);
                                }
                            }
                        }
                    }
                }
        );

        storageHelper.setOnFileSelected((integer , documentFiles) -> {
            for (DocumentFile documentFile : documentFiles) {
                var document = documentWrap(documentFile);
                switch (document.getExtension()) {
                    case "text" , "pl" , "txt" , "el" -> {
                        var stringBuilder = new StringBuilder();
                        try (var inputStream = document.openInputStream(this)) {
                            if (inputStream != null) {
                                var inputStreamReader = new InputStreamReader(inputStream);
                                var bufferedReader = new BufferedReader(inputStreamReader);
                                var receiveString = "";
                                while ((receiveString = bufferedReader.readLine()) != null) {
                                    stringBuilder.append("\n").append(receiveString);
                                }
                            }
                        } catch (FileNotFoundException e) {
                            showSimpleDialog(getString(R.string.fileNotFound) + "\n" + e ,
                                    GameDialogType.ERROR_DIALOG);
                        } catch (IOException e) {
                            showSimpleDialog(getString(R.string.fileReadFailed) + "\n" + e ,
                                    GameDialogType.ERROR_DIALOG);
                        }
                        postTextInDialogFrags(stringBuilder.toString());
                    }
                }
            }
            return null;
        });

        if (savedInstanceState != null) {
            if (processRestored) {
                // A new process: the engine starts again and the autosave is loaded on top.
                initServices();
                initControls();
                initGame(true);
            } else {
                restartServices();
                initControls();
            }
            slotAction = savedInstanceState.getInt("savedSlotAction", LOAD);
            gameViewModel.setCounterInterval(
                    savedInstanceState.getInt("savedCounterInterval", gameViewModel.getCounterInterval()));
            gameViewModel.setActionsVisible(
                    savedInstanceState.getBoolean("savedShowActions", true));
            gameViewModel.showCurrentStateIfEmpty();
            setActiveTab(savedInstanceState.getInt("savedActiveTab"));
        } else {
            initServices();
            initControls();
            initGame(false);
        }

        Log.i(TAG, "Game created");
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("savedActiveTab" , activeTab);
        // The system file picker may outlive this instance: remember what it was opened for.
        outState.putInt("savedSlotAction" , slotAction);
        outState.putInt("savedCounterInterval" , gameViewModel.getCounterInterval());
        outState.putBoolean("savedShowActions" , gameViewModel.isActionsShown());
        // Being saved means the screen is about to stop, and it will write the autosave.
        outState.putBoolean(STATE_AUTOSAVE , libQpProxy != null && !isFinishing()
                && libQpProxy.getGameState().gameRunning);
    }

    @Override
    protected void onStop() {
        super.onStop();
        autosave();
    }

    /**
     * Writes the autosave when the screen leaves the foreground: the system may end the
     * process at any time after that, and the game is then brought back from this file.
     * Nothing is written when the game is being closed or the screen is only rotated.
     */
    private void autosave() {
        if (libQpProxy == null || isFinishing() || isChangingConfigurations()) return;
        if (!libQpProxy.getGameState().gameRunning) return;
        final var proxy = libQpProxy;
        final var gameDir = proxy.getGameState().savesParent();
        if (gameDir == null) return;
        // Set before the write is queued: the process may end before it gets its turn.
        final var context = getApplicationContext();
        final var mark = AutosaveMark.requested(context , proxy.getGameState().gameId);
        Io.FILES.execute(() -> {
            try {
                var dir = createFindDFolder(gameDir , "saves");
                var file = dir == null ? null
                        : createFindDFile(dir , MimeType.TEXT , AUTOSAVE_FILENAME);
                if (file == null) {
                    QuestLog.error("Autosave" , "Cannot create the autosave file" , null);
                    return;
                }
                // The proxy outlives the screen, so the request stays valid if it is gone.
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    if (proxy.isStarted()) {
                        QuestLog.count("autosaves");
                        QuestLog.event("Autosave" , "Writing the autosave");
                        proxy.saveGameState(file.getUri() ,
                                () -> AutosaveMark.written(context , mark));
                    }
                });
            } catch (RuntimeException ex) {
                Log.e(TAG , "Cannot write the autosave" , ex);
                QuestLog.error("Autosave" , "Cannot write the autosave" , ex);
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode ,
                                           @NonNull String[] permissions ,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode , permissions , grantResults);
        storageHelper.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    protected void onActivityResult(int requestCode ,
                                    int resultCode ,
                                    @Nullable Intent data) {
        super.onActivityResult(requestCode , resultCode , data);
        storageHelper.getStorage().onActivityResult(requestCode , resultCode , data);
    }

    private void postTextInDialogFrags (String text) {
        var manager = getFragManager();
        if (manager != null) {
            for (var fragment : manager.getFragments()) {
                if ((Objects.equals(fragment.getTag() , "executorDialogFragment")
                        || Objects.equals(fragment.getTag() , "inputDialogFragment"))
                        && fragment instanceof GameDialogFrags dialogFragment) {
                    dialogFragment.applyTemplate(text);
                }
            }
        }
    }

    private void hideSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            var windowInsetsController =
                    WindowCompat.getInsetsController(getWindow() , activityGameBinding.getRoot());
            windowInsetsController.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            windowInsetsController.hide(WindowInsetsCompat.Type.systemBars());
            mDecorView.setOnApplyWindowInsetsListener((view, windowInsets) -> {
                if (windowInsets.isVisible(WindowInsetsCompat.Type.navigationBars())
                        || windowInsets.isVisible(WindowInsetsCompat.Type.statusBars())) {
                    windowInsetsController.hide(WindowInsetsCompat.Type.systemBars());
                }
                return view.onApplyWindowInsets(windowInsets);
            });
        } else {
            mDecorView.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE);
        }
    }

    private void showSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            var windowInsetsController =
                    WindowCompat.getInsetsController(getWindow() , activityGameBinding.getRoot());
            windowInsetsController.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            windowInsetsController.show(WindowInsetsCompat.Type.systemBars());
            mDecorView.setOnApplyWindowInsetsListener((view, windowInsets) -> {
                if (!windowInsets.isVisible(WindowInsetsCompat.Type.navigationBars())
                        || !windowInsets.isVisible(WindowInsetsCompat.Type.statusBars())) {
                    windowInsetsController.show(WindowInsetsCompat.Type.systemBars());
                }
                return view.onApplyWindowInsets(windowInsets);
            });
        } else {
            mDecorView.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            if (settingsController.isUseImmersiveMode) {
                mDecorView.setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            } else {
                mDecorView.setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            }
        }
    }

    private void initControls() {
        setSupportActionBar(activityGameBinding.toolbar);
        actionBar = getSupportActionBar();
        // The bottom bar already says which page is open: no title in the top bar.
        if (actionBar != null) actionBar.setDisplayShowTitleEnabled(false);
    }

    private void initServices() {
        gameViewModel.startAudio();
        gameViewModel.attachAudioListener();
        gameViewModel.startLibQsp(com.questwave.player.model.libQP.QspEngine
                .fromId(getIntent().getStringExtra("gameEngine")));
        audioPlayer = gameViewModel.getAudioPlayer();
        libQpProxy = gameViewModel.getLibQspProxy();
    }

    private void restartServices() {
        gameViewModel.setFullPathGameDir(getIntent().getStringExtra("gameDirUri"));
        gameViewModel.attachAudioListener();
        audioPlayer = gameViewModel.getAudioPlayer();
        libQpProxy = gameViewModel.getLibQspProxy();
    }

    /**
     * Starts the game. With {@code restore} the autosave is loaded right after the start:
     * the game starts as usual and the saved state replaces it, which is the same as loading
     * the save by hand.
     */
    private void initGame(boolean restore) {
        var intent = getIntent();
        var gameId = intent.getStringExtra("gameId");
        var gameTitle = intent.getStringExtra("gameTitle");
        var gameDirUri = intent.getStringExtra("gameDirUri");
        gameViewModel.setFullPathGameDir(gameDirUri);
        var gameFileUri = intent.getStringExtra("gameFileUri");
        // Looking the folder and the file up asks the file provider; do it off the main
        // thread. The proxy belongs to the view model, so the game starts even if the
        // screen is recreated meanwhile.
        final var proxy = libQpProxy;
        final var context = getApplicationContext();
        Io.FILES.execute(() -> {
            final var started = android.os.SystemClock.uptimeMillis();
            var gameDir = DocumentFileCompat.fromFullPath(
                    context , gameDirUri ,
                    DocumentFileType.FOLDER , true
            );
            var gameFile = DocumentFileCompat.fromFullPath(
                    context , gameFileUri ,
                    DocumentFileType.FILE , true
            );
            QuestLog.event("Game", "Start: id=" + gameId + ", title=" + gameTitle
                    + ", dir=" + gameDirUri + " (found: " + (gameDir != null) + ")"
                    + ", file=" + gameFileUri + " (found: " + (gameFile != null) + ")"
                    + ", lookup " + (android.os.SystemClock.uptimeMillis() - started) + " ms");
            DocumentFile autosaveFile = null;
            if (restore && gameDir != null) {
                try {
                    var saves = createFindDFolder(gameDir , "saves");
                    autosaveFile = saves == null ? null : saves.findFile(AUTOSAVE_FILENAME);
                } catch (RuntimeException ex) {
                    Log.e(TAG , "Cannot look for the autosave" , ex);
                    QuestLog.error("Autosave" , "Cannot look for the autosave" , ex);
                }
            }
            final var autosave = autosaveFile;
            final var outdated = autosave != null && AutosaveMark.isMissing(context , gameId);
            final var autosaveTime = outdated ? autosave.lastModified() : 0;
            runOnUiThread(() -> {
                if (restore && autosave == null) {
                    // Nothing to return to: the same outcome as before autosaves existed.
                    QuestLog.event("Autosave" , "The process was recreated, but the autosave is missing");
                    Toast.makeText(context , R.string.gameClosedBySystem , Toast.LENGTH_LONG).show();
                    // The engine was started for this screen: stop it, or the next game
                    // would find it still running.
                    gameViewModel.stopAudio();
                    gameViewModel.stopLibQsp();
                    finish();
                    return;
                }
                proxy.runGame(gameId, gameTitle, gameDir, gameFile);
                if (autosave != null) {
                    QuestLog.event("Autosave" , "Restoring the game from the autosave"
                            + (outdated ? "; the last one was not written, this one is older" : ""));
                    var message = outdated
                            ? context.getString(R.string.autosaveOutdated ,
                                    DateUtils.formatDateTime(context , autosaveTime ,
                                            DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME))
                            : context.getString(R.string.autosaveRestored);
                    Toast.makeText(context , message , Toast.LENGTH_LONG).show();
                    gameViewModel.doWithCounterDisabled(() -> proxy.loadGameState(autosave.getUri()));
                }
            });
        });
    }

    private void openTab(int destinationId) {
        // Tabs replace each other: keep only the start destination below the current tab,
        // so switching tabs many times does not grow the back stack.
        var options = new NavOptions.Builder()
                .setLaunchSingleTop(true)
                .setPopUpTo(R.id.gameMainFragment , false)
                .build();
        navController.navigate(destinationId , null , options);
    }

    private void setActiveTab(int tab) {
        switch (tab) {
            case TAB_MAIN_DESC_AND_ACTIONS -> {
                openTab(R.id.gameMainFragment);
                var badge = navigationView.getBadge(R.id.menu_mainDesc);
                if (badge != null) navigationView.removeBadge(R.id.menu_mainDesc);
                setTitle(getString(R.string.mainDescTitle));
            }
            case TAB_OBJECTS -> {
                openTab(R.id.gameObjectFragment);
                var badge = navigationView.getBadge(R.id.menu_inventory);
                if (badge != null) navigationView.removeBadge(R.id.menu_inventory);
                setTitle(getString(R.string.inventoryTitle));
            }
            case TAB_VARS_DESC -> {
                openTab(R.id.gameVarsFragment);
                var badge = navigationView.getBadge(R.id.menu_varsDesc);
                if (badge != null) navigationView.removeBadge(R.id.menu_varsDesc);
                setTitle(getString(R.string.varsDescTitle));
            }
        }

        activeTab = tab;
    }

    private void setTitle(String title) {
        actionBar.setTitle(title);
    }

    public void warnUser(int id) {
        if (!isMainThread()) {
            runOnUiThread(() -> warnUser(id));
        } else {
            var label = navController.getCurrentDestination().getLabel();
            if (label != null) {
                switch (id) {
                    case TAB_MAIN_DESC_AND_ACTIONS -> {
                        if (!label.equals("GameMainFragment"))
                            navigationView.getOrCreateBadge(R.id.menu_mainDesc);
                    }
                    case TAB_OBJECTS -> {
                        if (!label.equals("GameObjectFragment"))
                            navigationView.getOrCreateBadge(R.id.menu_inventory);
                    }
                    case TAB_VARS_DESC -> {
                        if (!label.equals("GameVarsFragment"))
                            navigationView.getOrCreateBadge(R.id.menu_varsDesc);
                    }
                }
            }
        }
    }

    @Override
    protected void onDestroy() {
        // Null when onCreate() bailed out early.
        if (libQpProxy != null) {
            libQpProxy.detachGameInterface(gameViewModel);
        }
        gameViewModel.removeCallback();
        super.onDestroy();
        Log.i(TAG,"Game destroyed");
    }

    @Override
    public void onPause() {
        audioPlayer.pause();
        gameViewModel.setScreenActive(false);
        super.onPause();
    }

    @Override
    public void onResume() {
        super.onResume();
        settingsController = gameViewModel.getSettingsController();
        applySettings();
        // The immersive mode may have been switched in the settings meanwhile.
        if (mDecorView != null) {
            if (settingsController.isUseImmersiveMode) {
                hideSystemUI();
            } else {
                showSystemUI();
            }
            WindowInsetsUtil.refreshGameScreenInsets(activityGameBinding.appBarLayout,
                    activityGameBinding.gameFragHost, activityGameBinding.bottomNavigationView);
        }
        // Set up audio even while the game is still loading, or it would stay muted.
        audioPlayer.setSoundEnabled(settingsController.isSoundEnabled);
        audioPlayer.resume();
        // Before the check below: a game that starts meanwhile starts the counter itself.
        gameViewModel.setScreenActive(true);
        if (libQpProxy.getGameState().gameRunning) {
            gameViewModel.setCallback();
            // Files may have changed while the screen was away.
            refreshSaveSlots();
        }
    }

    public void applySettings() {
        if (!isMainThread()) {
            runOnUiThread(this::applySettings);
        } else {
            // Only changes the locale when it really differs: setting the same language
            // again as "ru" over "ru_RU" restarted the game screen on every start.
            AppLocaleUtil.applyPreferredLanguage(this,
                    settingsController.language.equals("ru") ? "ru" : "en");
        }
    }

    // Engine events can arrive while the activity is in the background, where
    // DialogFragment.show() throws IllegalStateException.
    private static void showAllowingStateLoss(@NonNull FragmentManager manager,
                                              @NonNull DialogFragment dialog,
                                              @NonNull String tag) {
        manager.beginTransaction()
                .setReorderingAllowed(true)
                .add(dialog , tag)
                .commitAllowingStateLoss();
    }

    private void promptCloseGame() {
        if (!isMainThread()) {
            runOnUiThread(this::promptCloseGame);
        } else {
            var dialogFragment = new GameDialogFrags();
            dialogFragment.setDialogType(GameDialogType.CLOSE_DIALOG);
            dialogFragment.setCancelable(false);
            var manager = getFragManager();
            if (manager == null) return;
            dialogFragment.show(manager , "closeGameDialogFragment");
        }
    }

    public void showSavePopup() {
        if (!isMainThread()) {
            runOnUiThread(this::showSavePopup);
        } else {
            mainMenu.performIdentifierAction(R.id.menu_saveGame , 0);
        }
    }

    public void showSimpleDialog(@NonNull String inputString ,
                                 @NonNull GameDialogType dialogType) {
        if (!isMainThread()) {
            runOnUiThread(() -> showSimpleDialog(inputString , dialogType));
        } else {
            var manager = getFragManager();
            if (manager == null) return;

            switch (dialogType) {
                case ERROR_DIALOG -> {
                    var dialogFragment = new GameDialogFrags();
                    dialogFragment.setDialogType(GameDialogType.ERROR_DIALOG);
                    dialogFragment.setMessage(inputString);
                    // A newer error replaces the one on screen instead of stacking on it.
                    var shown = manager.findFragmentByTag("errorDialogFragment");
                    if (shown != null) {
                        manager.beginTransaction().remove(shown).commitAllowingStateLoss();
                    }
                    showAllowingStateLoss(manager , dialogFragment , "errorDialogFragment");
                }
                case IMAGE_DIALOG -> {
                    var dialogFragment = new GameDialogFrags();
                    dialogFragment.setDialogType(GameDialogType.IMAGE_DIALOG);
                    dialogFragment.pathToImage.set(inputString);
                    showAllowingStateLoss(manager , dialogFragment , "imageDialogFragment");
                }
                case LOAD_DIALOG -> {
                    var dialogFragment = new GameDialogFrags();
                    dialogFragment.setDialogType(GameDialogType.LOAD_DIALOG);
                    dialogFragment.setCancelable(true);
                    showAllowingStateLoss(manager , dialogFragment , "loadGameDialogFragment");
                }
            }
        }
    }

    /** An error dialog with a button that retries the game on the old QSP 5.7.0 engine. */
    public void showEngineOfferDialog(@NonNull String message) {
        if (!isMainThread()) {
            runOnUiThread(() -> showEngineOfferDialog(message));
            return;
        }
        var manager = getFragManager();
        if (manager == null) return;
        var dialogFragment = new GameDialogFrags();
        dialogFragment.setDialogType(GameDialogType.ERROR_DIALOG);
        dialogFragment.setMessage(message);
        dialogFragment.setOfferOldEngine(true);
        var shown = manager.findFragmentByTag("errorDialogFragment");
        if (shown != null) {
            manager.beginTransaction().remove(shown).commitAllowingStateLoss();
        }
        showAllowingStateLoss(manager , dialogFragment , "errorDialogFragment");
    }

    /** An error dialog with a button that opens the "all files access" setting. */
    public void showFilesAccessOfferDialog(@NonNull String message) {
        if (!isMainThread()) {
            runOnUiThread(() -> showFilesAccessOfferDialog(message));
            return;
        }
        var manager = getFragManager();
        if (manager == null) return;
        var dialogFragment = new GameDialogFrags();
        dialogFragment.setDialogType(GameDialogType.ERROR_DIALOG);
        dialogFragment.setMessage(message);
        dialogFragment.setOfferFilesAccess(true);
        var shown = manager.findFragmentByTag("errorDialogFragment");
        if (shown != null) {
            manager.beginTransaction().remove(shown).commitAllowingStateLoss();
        }
        showAllowingStateLoss(manager , dialogFragment , "errorDialogFragment");
    }

    /**
     * Closes this game screen and opens the same game again on QSP 5.7.0. The choice is
     * reported back to the game list, which stores it with the game.
     */
    private void retryOnOldEngine() {
        var oldEngine = com.questwave.player.model.libQP.QspEngine.QSP_5_7_0;
        QuestLog.event("Engine" , "The game did not open; trying it on QSP " + oldEngine.version());
        var retry = new Intent(getIntent());
        retry.putExtra("gameEngine" , oldEngine.id());
        var result = new Intent();
        result.putExtra("gameId" , getIntent().getStringExtra("gameId"));
        result.putExtra("gameEngine" , oldEngine.id());
        gameViewModel.stopAudio();
        gameViewModel.stopLibQsp();
        gameViewModel.removeCallback();
        setResult(RESULT_OK , result);
        startActivity(retry);
        finish();
    }

    public void showMessageDialog (@Nullable String inputString ,
                                   @NonNull CountDownLatch latch) {
        if (!isMainThread()) {
            runOnUiThread(() -> showMessageDialog(inputString, latch));
        } else {
            var config = libQpProxy.getGameState().interfaceConfig;
            var stripped = config.useHtml
                    ? gameViewModel.getHtmlProcessor().removeHTMLTags(inputString)
                    : inputString;
            var processedMsg = stripped == null ? "" : stripped;
            if (gameViewModel.outputBooleanObserver.hasObservers()) {
                gameViewModel.outputBooleanObserver = new MutableLiveData<>();
            }
            var pending = gameViewModel.pendingDialog;
            showWaitedDialog("showMessageDialogFragment" , () -> {
                var dialogFragment = new GameDialogFrags();
                dialogFragment.setDialogType(GameDialogType.MESSAGE_DIALOG);
                dialogFragment.setProcessedMsg(processedMsg);
                dialogFragment.setCancelable(false);
                return dialogFragment;
            });
            gameViewModel.outputBooleanObserver.observeForever(aBoolean -> {
                if (aBoolean) {
                    pending.clear();
                    latch.countDown();
                }
            });
        }
    }

    public void showInputDialog (@Nullable String inputString ,
                                 @NonNull ArrayBlockingQueue<String> inputQueue) {
        if (!isMainThread()) {
            runOnUiThread(() -> showInputDialog(inputString, inputQueue));
        } else {
            showTextDialog(GameDialogType.INPUT_DIALOG , "inputDialogFragment" ,
                    inputString , "userInputTitle" , R.string.userInputTitle , inputQueue);
        }
    }

    public void showExecutorDialog (@Nullable String inputString ,
                                    @NonNull ArrayBlockingQueue<String> inputQueue) {
        if (!isMainThread()) {
            runOnUiThread(() -> showExecutorDialog(inputString, inputQueue));
        } else {
            showTextDialog(GameDialogType.EXECUTOR_DIALOG , "executorDialogFragment" ,
                    inputString , "execStringTitle" , R.string.execStringTitle , inputQueue);
        }
    }

    private void showTextDialog(@NonNull GameDialogType type , @NonNull String tag ,
                                @Nullable String inputString , @NonNull String defaultKey ,
                                int defaultTitle , @NonNull ArrayBlockingQueue<String> inputQueue) {
        var config = libQpProxy.getGameState().interfaceConfig;
        var stripped = config.useHtml
                ? gameViewModel.getHtmlProcessor().removeHTMLTags(inputString)
                : inputString;
        var message = stripped == null ? ""
                : stripped.equals(defaultKey) ? getString(defaultTitle) : stripped;
        if (gameViewModel.outputTextObserver.hasObservers()) {
            gameViewModel.outputTextObserver = new MutableLiveData<>();
        }
        var pending = gameViewModel.pendingDialog;
        showWaitedDialog(tag , () -> {
            var dialogFragment = new GameDialogFrags();
            dialogFragment.setDialogType(type);
            dialogFragment.setMessage(message);
            dialogFragment.setCancelable(false);
            return dialogFragment;
        });
        gameViewModel.outputTextObserver.observeForever(text -> {
            pending.clear();
            inputQueue.offer(text);
        });
    }

    public void showMenuDialog (@NonNull ArrayList<String> items ,
                                @NonNull ArrayBlockingQueue<Integer> resultQueue) {
        if (!isMainThread()) {
            runOnUiThread(() -> showMenuDialog(items, resultQueue));
        } else {
            if (gameViewModel.outputIntObserver.hasObservers()) {
                gameViewModel.outputIntObserver = new MutableLiveData<>();
            }
            var pending = gameViewModel.pendingDialog;
            showWaitedDialog("showMenuDialogFragment" , () -> {
                var dialogFragment = new GameDialogFrags();
                dialogFragment.setDialogType(GameDialogType.MENU_DIALOG);
                dialogFragment.setItems(items);
                // A tap outside or Back closes the menu; the dialog then reports -1, which
                // means that nothing was chosen (see GameDialogFrags.onCancel).
                dialogFragment.setCancelable(true);
                return dialogFragment;
            });
            gameViewModel.outputIntObserver.observeForever(result -> {
                pending.clear();
                resultQueue.offer(result);
            });
        }
    }

    /**
     * Shows a dialog the engine waits for. This screen may have been replaced since the engine
     * asked, so the current one shows it; without one, the next does in onPostResume().
     */
    private void showWaitedDialog(@NonNull String tag ,
                                  @NonNull Supplier<DialogFragment> factory) {
        gameViewModel.pendingDialog.set(tag , factory);
        var screen = gameViewModel.gameActivityObservableField.get();
        var manager = screen == null ? null : screen.getFragManager();
        if (manager != null) showAllowingStateLoss(manager , factory.get() , tag);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        var manager = getFragManager();
        if (manager == null) return;
        // A dialog shown a moment ago must be counted as shown.
        manager.executePendingTransactions();
        var pending = gameViewModel.pendingDialog;
        var dialog = pending.createMissing(tag -> manager.findFragmentByTag(tag) != null);
        if (dialog != null) showAllowingStateLoss(manager , dialog , pending.tag());
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        mainMenu = menu;
        getMenuInflater()
                .inflate(R.menu.menu_game , menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(@NonNull Menu menu) {
        var gameRunning = libQpProxy.getGameState().gameRunning;
        menu.setGroupVisible(R.id.menuGroup_running , gameRunning);
        if (gameRunning) {
            // The folder is listed in the background (refreshSaveSlots) and after every
            // save. The menu is also built when the screen appears, so never read the folder
            // here: until the list is known the slots are left out, and the menu is built
            // again as soon as the background read has finished.
            var slots = cachedSaveSlots;
            if (!saveSlotsLoaded && saveSlotsGeneration == 0) refreshSaveSlots();
            if (slots != null) {
                var loadItem = menu.findItem(R.id.menu_loadGame);
                addSaveSlotsSubMenu(loadItem, LOAD, slots);
                var saveItem = menu.findItem(R.id.menu_saveGame);
                addSaveSlotsSubMenu(saveItem, SAVE, slots);
            }
            // Only offered when there is something to delete.
            var deleteItem = menu.findItem(R.id.menu_deleteSave);
            if (deleteItem != null) {
                if (slots != null && hasAnySave(slots)) {
                    addDeleteSaveSubMenu(deleteItem, slots);
                } else {
                    deleteItem.setVisible(false);
                }
            }
        }
        return true;
    }

    /** One save file and its modification time, read together off the main thread. */
    private record SaveSlot(DocumentFile file, long modified) {
    }

    /** The "saves" folder of the game and the files in it, by name. */
    private record SaveSlots(DocumentFile dir, Map<String, SaveSlot> files) {
    }

    // Main thread only; null means "unknown, read it".
    private SaveSlots cachedSaveSlots;
    private int saveSlotsGeneration;
    // True once a background read has finished (even if it found nothing).
    private boolean saveSlotsLoaded;

    /**
     * Forgets the cached list and reads the save folder again in the background, so that
     * opening the menu does not wait for the file provider.
     */
    public void refreshSaveSlots() {
        final var generation = ++saveSlotsGeneration;
        cachedSaveSlots = null;
        saveSlotsLoaded = false;
        final var gameDir = libQpProxy.getGameState().savesParent();
        if (gameDir == null) return;
        Io.FILES.execute(() -> {
            final var started = android.os.SystemClock.uptimeMillis();
            var slots = readSaveSlots(gameDir);
            QuestLog.event("Save" , "Save slots read in the background: "
                    + (slots == null ? "none" : slots.files().size() + " files")
                    + ", " + (android.os.SystemClock.uptimeMillis() - started) + " ms"
                    + ", generation " + generation);
            runOnUiThread(() -> {
                if (generation != saveSlotsGeneration || isDestroyed()) return;
                cachedSaveSlots = slots;
                saveSlotsLoaded = true;
                invalidateOptionsMenu();
            });
        });
    }

    @Nullable
    private SaveSlots readSaveSlots(@Nullable DocumentFile gameDir) {
        try {
            if (gameDir == null) return null;
            var dir = createFindDFolder(gameDir , "saves");
            if (dir == null) return null;
            var files = new HashMap<String, SaveSlot>();
            for (var file : dir.listFiles()) {
                var name = file.getName();
                if (name != null) files.put(name , new SaveSlot(file , file.lastModified()));
            }
            return new SaveSlots(dir , files);
        } catch (RuntimeException ex) {
            // A revoked permission or a failing provider must not break the menu.
            Log.e(TAG , "Cannot read the save slots" , ex);
            QuestLog.error("Save" , "Cannot read the save slots" , ex);
            return null;
        }
    }

    private void addSaveSlotsSubMenu(MenuItem parent, int action, @Nullable SaveSlots slots) {
        if (parent == null || slots == null) {
            return;
        }

        final var proxy = libQpProxy;
        final var savesDir = slots.dir();

        var id = parent.getItemId();
        mainMenu.removeItem(id);

        var order = action == LOAD ? 2 : 3;
        var subMenu = mainMenu.addSubMenu(
                R.id.menuGroup_running ,
                id ,
                order ,
                parent.getTitle()
        );
        subMenu.setHeaderTitle(getString(R.string.selectSlot));

        MenuItem item;
        for (int i = 0; i < MAX_SAVE_SLOTS; i++) {
            final var filename = getSaveSlotFilename(i);
            final var slot = slots.files().get(filename);
            final var loadFile = slot == null ? null : slot.file();
            final var slotNumber = i + 1;
            var title = "";

            if (slot != null) {
                var lastMod = DateFormat.format(
                        "yyyy-MM-dd HH:mm:ss" ,
                        slot.modified()
                ).toString();
                title = getString(R.string.slotPresent, i + 1, lastMod);
            } else {
                title = getString(R.string.slotEmpty, i + 1);
            }

            item = subMenu.add(title);
            item.setOnMenuItemClickListener(menuItem -> {
                QuestLog.event(action == LOAD ? "Load" : "Save", "Slot " + slotNumber
                        + " chosen, file in the slot: " + (loadFile != null));
                switch (action) {
                    case LOAD -> {
                        if (loadFile != null) {
                            gameViewModel.doWithCounterDisabled(() ->
                                    proxy.loadGameState(loadFile.getUri()));
                        }
                    }
                    case SAVE -> Io.FILES.execute(() -> {
                        // Looking for or creating the file is disk work: not on the main thread.
                        var saveFile = createFindDFile(
                                savesDir ,
                                MimeType.TEXT ,
                                filename
                        );
                        if (saveFile != null) {
                            // The proxy lives longer than the screen: save even if it was rotated.
                            runOnUiThread(() -> proxy.saveGameState(saveFile.getUri()));
                        }
                    });
                }
                return true;
            });
        }

        // The autosave is the seventh entry of the load list; it is never a place to save to.
        if (action == LOAD) {
            final var autosave = slots.files().get(AUTOSAVE_FILENAME);
            if (autosave != null) {
                // Without the year and seconds: the menu cuts a longer line with "...".
                var lastMod = DateFormat.format("MM-dd HH:mm" , autosave.modified());
                item = subMenu.add(getString(R.string.autosave) + " - " + lastMod);
                item.setOnMenuItemClickListener(menuItem -> {
                    QuestLog.event("Load" , "The autosave was chosen");
                    gameViewModel.doWithCounterDisabled(() ->
                            proxy.loadGameState(autosave.file().getUri()));
                    return true;
                });
            }
        }

        switch (action) {
            case LOAD -> {
                item = subMenu.add(getString(R.string.loadFrom));
                item.setOnMenuItemClickListener(item12 -> {
                    startReadOrWriteSave(LOAD);
                    return true;
                });
            }
            case SAVE -> {
                item = subMenu.add(getString(R.string.saveTo));
                item.setOnMenuItemClickListener(item1 -> {
                    startReadOrWriteSave(SAVE);
                    return true;
                });
            }
        }
    }

    private boolean hasAnySave(@NonNull SaveSlots slots) {
        for (int i = 0; i < MAX_SAVE_SLOTS; i++) {
            if (slots.files().containsKey(getSaveSlotFilename(i))) return true;
        }
        return slots.files().containsKey(AUTOSAVE_FILENAME);
    }

    /** Lists the saves that exist (empty slots are left out); a tap asks before deleting. */
    private void addDeleteSaveSubMenu(@NonNull MenuItem parent, @NonNull SaveSlots slots) {
        var id = parent.getItemId();
        var title = parent.getTitle();
        mainMenu.removeItem(id);
        // Order 3 puts it after "Save" (added just before) and before the game list.
        var subMenu = mainMenu.addSubMenu(R.id.menuGroup_running , id , 3 , title);
        subMenu.setHeaderTitle(getString(R.string.deleteSaveHeader));

        for (int i = 0; i < MAX_SAVE_SLOTS; i++) {
            final var slot = slots.files().get(getSaveSlotFilename(i));
            if (slot == null) continue;
            final var slotNumber = i + 1;
            final var label = getString(R.string.slotPresent , slotNumber ,
                    DateFormat.format("yyyy-MM-dd HH:mm:ss" , slot.modified()).toString());
            subMenu.add(label).setOnMenuItemClickListener(menuItem -> {
                confirmDeleteSave(slot.file() ,
                        getString(R.string.deleteSlotQuestion , slotNumber) , label ,
                        getString(R.string.slotDeleted , slotNumber));
                return true;
            });
        }

        final var autosave = slots.files().get(AUTOSAVE_FILENAME);
        if (autosave != null) {
            final var label = getString(R.string.autosave) + " - "
                    + DateFormat.format("MM-dd HH:mm" , autosave.modified());
            subMenu.add(label).setOnMenuItemClickListener(menuItem -> {
                confirmDeleteSave(autosave.file() ,
                        getString(R.string.deleteAutosaveQuestion) , label ,
                        getString(R.string.autosaveDeleted));
                return true;
            });
        }
    }

    private void confirmDeleteSave(@NonNull DocumentFile file , @NonNull String question ,
                                   @NonNull String label , @NonNull String doneMessage) {
        QuestLog.event("Save" , "Delete asked for " + file.getName());
        var dialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(question)
                .setMessage(getString(R.string.deleteSaveNote , label))
                .setNegativeButton(android.R.string.cancel , null)
                .setPositiveButton(R.string.deleteSaveAction ,
                        (d , which) -> deleteSave(file , doneMessage))
                .create();
        dialog.show();
        // The destructive choice is marked by colour, the other one stays as it is.
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setTextColor(
                com.google.android.material.color.MaterialColors.getColor(
                        this , androidx.appcompat.R.attr.colorError , android.graphics.Color.RED));
    }

    private void deleteSave(@NonNull DocumentFile file , @NonNull String doneMessage) {
        final var appContext = getApplicationContext();
        final var name = file.getName();
        Io.FILES.execute(() -> {
            var deleted = false;
            try {
                deleted = file.delete();
            } catch (RuntimeException ex) {
                Log.e(TAG , "Cannot delete the save" , ex);
                QuestLog.error("Save" , "Cannot delete the save " + name , ex);
            }
            final var ok = deleted;
            if (ok) QuestLog.count("deleted");
            QuestLog.event("Save" , "Deleted " + name + ": " + ok);
            runOnUiThread(() -> {
                Toast.makeText(appContext , ok ? doneMessage : getString(R.string.saveDeleteFailed) ,
                        Toast.LENGTH_SHORT).show();
                // Also after a failure: the folder may have changed.
                if (!isDestroyed()) refreshSaveSlots();
            });
        });
    }

    private void startReadOrWriteSave (int slotAction) {
        Intent mIntent;
        switch (slotAction) {
            case LOAD -> {
                mIntent = new Intent(Intent.ACTION_GET_CONTENT);
                mIntent.putExtra(Intent.ACTION_GET_CONTENT , true);
                mIntent.setType("application/octet-stream");
                this.slotAction = slotAction;
                saveResultLaunch.launch(mIntent);
            }
            case SAVE -> {
                mIntent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                var gameFile = libQpProxy.getGameState().gameFile;
                var fileName = gameFile != null ? gameFile.getName() : null;
                var extraValue = (fileName != null ? fileName : "game") + ".sav";
                mIntent.putExtra(Intent.EXTRA_TITLE , extraValue);
                mIntent.setType("application/octet-stream");
                this.slotAction = slotAction;
                saveResultLaunch.launch(mIntent);
            }
        }
    }

    @NonNull
    @Contract(pure = true)
    private String getSaveSlotFilename(int slot) {
        return (slot + 1) + ".sav";
    }

    @SuppressLint("NonConstantResourceId")
    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int itemId = item.getItemId();
        switch (itemId) {
            case R.id.menu_userInput -> {
                if (settingsController.isUseExecString) {
                    libQpProxy.onUseExecutorString();
                } else {
                    libQpProxy.onInputAreaClicked();
                }
                return true;
            }
            case R.id.menu_gameStock -> {
                promptCloseGame();
                return true;
            }
            case R.id.menu_options -> {
                startActivity(new Intent().setClass(this , SettingsActivity.class));
                return true;
            }
            case R.id.menu_newGame -> {
                libQpProxy.restartGame();
                setActiveTab(TAB_MAIN_DESC_AND_ACTIONS);
                return true;
            }
            default -> {
                return itemId == R.id.menu_loadGame || itemId == R.id.menu_saveGame
                        || itemId == R.id.menu_deleteSave;
            }
        }
    }

    @Override
    public void onDialogPositiveClick(@NonNull DialogFragment dialog) {
        var dialogTag = dialog.getTag();
        if (dialogTag != null) {
            switch (dialogTag) {
                case "closeGameDialogFragment" -> {
                    gameViewModel.stopAudio();
                    gameViewModel.stopLibQsp();
                    gameViewModel.removeCallback();
                    finish();
                }
                case "inputDialogFragment" , "executorDialogFragment" -> {
                    var inputBox = dialog.requireDialog().getWindow().findViewById(R.id.inputBox_edit);
                    if (inputBox != null) {
                        var editText = (TextInputLayout) inputBox;
                        if (editText.getEditText() != null) {
                            var outputText = editText.getEditText().getText().toString();
                            if (Objects.equals(outputText , "")) {
                                gameViewModel.outputTextObserver.setValue("");
                            } else {
                                gameViewModel.outputTextObserver.setValue(outputText);
                            }
                        }
                    }
                }
                case "loadGameDialogFragment" -> startReadOrWriteSave(LOAD);
                case "showMessageDialogFragment" -> gameViewModel.outputBooleanObserver.setValue(true);
            }
        }
    }

    @Override
    public void onDialogNegativeClick(DialogFragment dialog) {
        if (dialog.getTag() != null) {
            switch (dialog.getTag()) {
                case "showMenuDialogFragment" ->
                        gameViewModel.outputIntObserver.setValue(-1);
                case "inputDialogFragment" , "executorDialogFragment" ->
                        storageHelper.openFilePicker("text/plain");
                case "errorDialogFragment" -> retryOnOldEngine();
            }
        }
    }

    @Override
    public void onDialogListClick(DialogFragment dialog , int which) {
        if (dialog != null) {
            if (Objects.equals(dialog.getTag() , "showMenuDialogFragment")) {
                gameViewModel.outputIntObserver.setValue(which);
            }
        }
    }
}
