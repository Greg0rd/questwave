package com.questwave.player.ui.stock;

import static com.questwave.player.helpers.utils.FileUtil.deleteDirectory;
import static com.questwave.player.helpers.utils.FileUtil.documentWrap;
import static com.questwave.player.ui.stock.StockViewModel.CODE_PICK_DIR_FILE;
import static com.questwave.player.ui.stock.StockViewModel.CODE_PICK_IMAGE_FILE;
import static com.questwave.player.ui.stock.StockViewModel.CODE_PICK_MOD_FILE;
import static com.questwave.player.ui.stock.StockViewModel.CODE_PICK_PATH_FILE;
import static com.questwave.player.ui.stock.StockViewModel.CODE_PICK_ROOT_FOLDER;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.util.Log;

import com.questwave.player.helpers.diagnostics.QuestLog;
import com.questwave.player.helpers.utils.ThemeUtil;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.view.ActionMode;
import androidx.core.app.ActivityCompat;
import androidx.core.splashscreen.SplashScreen;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.RecyclerView;

import com.anggrayudi.storage.SimpleStorageHelper;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import com.questwave.player.helpers.diagnostics.CrashReport;
import com.questwave.player.BuildConfig;
import com.questwave.player.QuestwaveApplication;
import com.questwave.player.R;
import com.questwave.player.databinding.ActivityStockBinding;
import com.questwave.player.dto.stock.InnerGameData;
import com.questwave.player.helpers.utils.AppLocaleUtil;
import com.questwave.player.helpers.utils.Io;
import com.questwave.player.helpers.utils.ViewUtil;
import com.questwave.player.helpers.utils.WindowInsetsUtil;
import com.questwave.player.ui.dialogs.StockDialogFrags;
import com.questwave.player.ui.dialogs.StockDialogType;
import com.questwave.player.ui.dialogs.StockPatternDialogFrags;
import com.questwave.player.ui.settings.SettingsActivity;
import com.questwave.player.ui.settings.SettingsController;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

public class StockActivity extends AppCompatActivity implements
        StockPatternDialogFrags.StockPatternDialogList, StockPatternFragment.StockPatternFragmentList {

    private static final int READ_EXTERNAL_STORAGE_CODE = 200;
    private static final int POST_NOTIFICATION = 203;
    private static final String KEY_ALL_FILES_ASKED = "all_files_access_asked";
    private final String TAG = this.getClass().getSimpleName();
    public SettingsController settingsController;
    private StockViewModel stockViewModel;
    // The game screen reports back when the player let it retry the game on another engine.
    private final ActivityResultLauncher<Intent> gameLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult() ,
            result -> {
                var data = result.getData();
                if (result.getResultCode() != RESULT_OK || data == null) return;
                var selected = stockViewModel == null ? null : stockViewModel.getTempGameData();
                var gameId = data.getStringExtra("gameId");
                if (selected == null || gameId == null || !gameId.equals(selected.id)) return;
                stockViewModel.setGameEngine(com.questwave.player.model.libQP.QspEngine
                        .fromId(data.getStringExtra("gameEngine")));
            });

    private NavController navController;

    private ActionMode actionMode;
    private boolean reloadSettingsOnResume;
    protected ActivityStockBinding activityStockBinding;
    private boolean isEnable = false;
    private boolean libraryHasGames = false;
    private androidx.databinding.Observable.OnPropertyChangedCallback fabMenuCallback;
    private android.animation.ValueAnimator fabShapeAnimator;
    private FloatingActionButton mFAB;
    private RecyclerView mRecyclerView;
    private final ArrayList<InnerGameData> selectList = new ArrayList<>();

    private final SimpleStorageHelper storageHelper = new SimpleStorageHelper(this);

    public void setRecyclerView(RecyclerView mRecyclerView) {
        this.mRecyclerView = mRecyclerView;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        // SplashScreen applies postSplashScreenTheme; reapply dynamic colours after that
        // theme hand-off and before inflating any views.
        ThemeUtil.applyDynamicColors(this);
        WindowInsetsUtil.enableEdgeToEdge(this);

        activityStockBinding = ActivityStockBinding.inflate(getLayoutInflater());
        stockViewModel = new ViewModelProvider(this).get(StockViewModel.class);
        activityStockBinding.setStockVM(stockViewModel);
        stockViewModel.activityObservableField.set(this);

        mFAB = activityStockBinding.stockFAB;
        WindowInsetsUtil.applyBottomAndEndInsetsToMargins(mFAB);
        mFAB.setOnClickListener(view -> stockViewModel.isHideFABMenu.set(!stockViewModel.isHideFABMenu.get()));
        var copyFAB = activityStockBinding.copyFAB;
        copyFAB.setOnClickListener(v -> {
            stockViewModel.isHideFABMenu.set(true);
            stockViewModel.showDialogInstall();
        });
        var createFAB = activityStockBinding.createFAB;
        createFAB.setOnClickListener(view -> {
            stockViewModel.isHideFABMenu.set(true);
            showDirPickerDialog(CODE_PICK_ROOT_FOLDER);
        });
        activityStockBinding.fabScrim.setOnClickListener(view -> stockViewModel.isHideFABMenu.set(true));
        fabMenuCallback = new androidx.databinding.Observable.OnPropertyChangedCallback() {
            @Override
            public void onPropertyChanged(androidx.databinding.Observable sender , int propertyId) {
                updateFabLook(true);
            }
        };
        stockViewModel.isHideFABMenu.addOnPropertyChangedCallback(fabMenuCallback);
        updateFabLook(false);
        // The search only makes sense when there is something to search in.
        stockViewModel.getGameData().observe(this , list -> {
            var all = stockViewModel.getSortedGames();
            boolean has = all != null && !all.isEmpty();
            if (has != libraryHasGames) {
                libraryHasGames = has;
                invalidateOptionsMenu();
            }
        });

        storageHelper.setOnFileSelected((integer , documentFiles) -> {
            if (documentFiles != null) {
                switch (integer) {
                    case CODE_PICK_IMAGE_FILE -> {
                        for (var file : documentFiles) {
                            var document = documentWrap(file);
            switch (document.getExtension().toLowerCase(java.util.Locale.ROOT)) {
                                case "png" , "jpg" , "jpeg" -> {
                                    try {
                                        getContentResolver().takePersistableUriPermission(
                                                document.getUri() ,
                                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                                                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                                    } catch (SecurityException ex) {
                                        // A file:// or a one-time URI cannot be kept; the
                                        // picture is still used now.
                                        Log.w(TAG , "The permission to the picture was not kept" , ex);
                                    }
                                    stockViewModel.setTempImageFile(document.getDocumentFile());
                                }
                            }
                        }
                    }
                    case CODE_PICK_PATH_FILE -> {
                        for (var file : documentFiles) {
                            var document = documentWrap(file);
                            if ("qsp".equals(document.getExtension()))
                                stockViewModel.setTempPathFile(document.getDocumentFile());
                        }
                    }
                    case CODE_PICK_MOD_FILE -> {
                        for (var file : documentFiles) {
                            var document = documentWrap(file);
                            if ("qsp".equals(document.getExtension()))
                                stockViewModel.setTempModFile(document.getDocumentFile());
                        }
                    }
                }

            } else {
                showErrorDialog("File is not selected");
            }
            return null;
        });

        storageHelper.setOnFolderSelected((integer , documentFile) -> {
            if (documentFile != null) {
                switch (integer) {
                    case CODE_PICK_DIR_FILE -> {
                        stockViewModel.setTempInstallDir(documentFile);
                        stockViewModel.isSelectFolder.set(true);
                    }
                    case CODE_PICK_ROOT_FOLDER -> {
                        var application = (QuestwaveApplication) getApplication();
                        if (application != null) application.setCustomRootFolder(documentFile);
                    }
                }
            }

            return null;
        });

        // Ask only on a fresh start: after a rotation or recreation the system dialogs
        // and the settings screen would otherwise pop up again on top of the user.
        if (savedInstanceState == null) requestStartupPermissions();

        loadSettings();

        Log.i(TAG,"Stock Activity created");

        setContentView(activityStockBinding.getRoot());
        com.questwave.player.helpers.utils.TopBar.attach(this);
        if (QuestLog.isFull()) {
            showCrashReportIfAny();
        }

        var navFragment = (NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.stockFragHost);
        if (navFragment != null) {
            navController = navFragment.getNavController();
        }
        // Registered after the NavHostFragment exists, so it is asked first.
        getOnBackPressedDispatcher().addCallback(this , backCallback);
    }

    private void requestStartupPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(this , Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this , new String[]{ Manifest.permission.POST_NOTIFICATIONS } , POST_NOTIFICATION);
            }
        }


        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // The "all files access" screen is opened once. Opening it on every cold start
            // bothers a user who chose not to grant it (games can still be added through
            // the folder picker); the choice stays in the system settings.
            if (!Environment.isExternalStorageManager()) {
                // The preferences are read in the background: the first access in a process
                // reads the disk, which the main thread should not do while the screen starts.
                Io.FILES.execute(() -> {
                    var prefs = getSharedPreferences("startup" , MODE_PRIVATE);
                    if (prefs.getBoolean(KEY_ALL_FILES_ASKED , false)) return;
                    prefs.edit().putBoolean(KEY_ALL_FILES_ASKED , true).apply();
                    runOnUiThread(this::openAllFilesAccessSettings);
                });
            }
        } else {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    && ActivityCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                var permission = new String[]{ Manifest.permission.READ_EXTERNAL_STORAGE , Manifest.permission.WRITE_EXTERNAL_STORAGE};
                ActivityCompat.requestPermissions(this, permission , READ_EXTERNAL_STORAGE_CODE);
            }
        }
    }

    private void openAllFilesAccessSettings() {
        if (isFinishing() || isDestroyed()) return;
        try {
            Uri uri = Uri.parse("package:" + BuildConfig.APPLICATION_ID);
            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, uri);
            startActivity(intent);
        } catch (Exception ex) {
            Intent intent = new Intent();
            intent.setAction(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
            startActivity(intent);
        }
    }

    @Override
    protected void onActivityResult(int requestCode , int resultCode , @Nullable Intent data) {
        super.onActivityResult(requestCode , resultCode , data);
        storageHelper.getStorage().onActivityResult(requestCode , resultCode , data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode , @NonNull String[] permissions , @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode , permissions , grantResults);
        switch (requestCode) {
            case READ_EXTERNAL_STORAGE_CODE -> {
                if (grantResults.length > 0
                        && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    // Granted: nothing to tell.
                } else {
                    showPermissionMessage(R.string.permissionDeniedStorage);
                }
            }
            case POST_NOTIFICATION -> {
                if (grantResults.length > 0
                        && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    // Granted: nothing to tell.
                } else {
                    showPermissionMessage(R.string.permissionDeniedNotifications);
                }
            }
        }

        storageHelper.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    public boolean onSupportNavigateUp() {
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(false);
        }
        stockViewModel.isHideFAB.set(false);
        if (!isStockListShown()) {
            navController.popBackStack();
        }
        return true;
    }

    private final OnBackPressedCallback backCallback = new OnBackPressedCallback(true) {
        @Override
        public void handleOnBackPressed() {
            if (!stockViewModel.isHideFAB.get() && !stockViewModel.isHideFABMenu.get()) {
                stockViewModel.isHideFABMenu.set(true);
                return;
            }
            if (actionMode != null) {
                actionMode.finish();
                return;
            }
            if (getSupportActionBar() != null) {
                getSupportActionBar().setDisplayHomeAsUpEnabled(false);
            }
            var destination = navController == null ? null : navController.getCurrentDestination();
            if (destination != null && destination.getId() != R.id.stockRecyclerFragment) {
                stockViewModel.isHideFAB.set(false);
                navController.popBackStack();
            } else {
                // On the game list (or before the graph is ready): the default behaviour,
                // which leaves the screen.
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
                setEnabled(true);
            }
        }
    };

    private void loadSettings() {
        settingsController = stockViewModel.getSettingsController();
        stockViewModel.setController(settingsController);
        AppLocaleUtil.applyPreferredLanguage(this , settingsController.language);
    }

    private boolean isStockListShown() {
        var destination = navController == null ? null : navController.getCurrentDestination();
        return destination != null && destination.getId() == R.id.stockRecyclerFragment;
    }

    public void showErrorDialog(String errorMessage) {
        if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return;
        var fragmentManager = getSupportFragmentManager();
        if (fragmentManager.isStateSaved()) return;
        var dialogFragments = new StockDialogFrags();
        dialogFragments.setDialogType(StockDialogType.ERROR_DIALOG);
        dialogFragments.setMessage(errorMessage);
        // The newest message replaces the previous one in a single transaction,
        // so repeated errors never stack dialogs and no lifecycle method is called by hand.
        var transaction = fragmentManager.beginTransaction();
        var previous = fragmentManager.findFragmentByTag("errorDialogFragment");
        if (previous != null) {
            transaction.remove(previous);
        }
        dialogFragments.show(transaction , "errorDialogFragment");
    }

    public void showDialogFragment (DialogFragment dialogFragment , StockDialogType dialogType) {
        var tag = switch (dialogType) {
            case EDIT_DIALOG -> "editDialogFragment";
            case INSTALL_DIALOG -> "installDialogFragment";
            case SELECT_DIALOG -> "selectDialogFragment";
            default -> null;
        };
        if (tag == null) return;
        var fragmentManager = getSupportFragmentManager();
        // A second tap while the dialog is open (or being opened) must not open another one.
        if (fragmentManager.isStateSaved() || fragmentManager.findFragmentByTag(tag) != null) {
            return;
        }
        dialogFragment.show(fragmentManager , tag);
    }

    public void showFilePickerActivity(int requestCode , String[] mimeTypes) {
        storageHelper.openFilePicker(requestCode , false , mimeTypes);
    }

    private void showCrashReportIfAny() {
        var appContext = getApplicationContext();
        try {
            Io.FILES.execute(() -> {
                var report = CrashReport.collect(appContext);
                if (report == null) return;

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()
                            || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                        return;
                    }
                    new androidx.appcompat.app.AlertDialog.Builder(this)
                            .setTitle(R.string.crashReportTitle)
                            .setMessage(report)
                            .setCancelable(false)
                            .setPositiveButton(R.string.crashReportCopy , (dialog , which) -> {
                                var clipboard = getSystemService(android.content.ClipboardManager.class);
                                clipboard.setPrimaryClip(
                                        android.content.ClipData.newPlainText("Questwave" , report));
                                CrashReport.markSeen(this);
                            })
                            .setNegativeButton(R.string.crashReportClose ,
                                    (dialog , which) -> CrashReport.markSeen(this))
                            .show();
                });
            });
        } catch (RuntimeException ex) {
            Log.e(TAG , "Could not schedule crash report lookup" , ex);
        }
    }

    private long lastGameStartedAt;

    public void startGameActivity(Intent intent) {
        // A quick second tap on "Play" must not open a second game screen on the one engine.
        var now = android.os.SystemClock.elapsedRealtime();
        if (now - lastGameStartedAt < 2000) {
            QuestLog.event("Life" , "Ignored a second start of the game screen");
            return;
        }
        lastGameStartedAt = now;
        gameLauncher.launch(intent);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        // Keeps the codes of the open file and folder pickers, so a result is not lost if
        // the screen is recreated while a picker is open.
        storageHelper.onSaveInstanceState(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        storageHelper.onRestoreInstanceState(savedInstanceState);
    }

    public void showDirPickerDialog(int requestCode) {
        storageHelper.openFolderPicker(requestCode);
    }

    public void onItemClick(int position) {
        var gameData = stockViewModel.getDisplayedGame(position);
        if (gameData == null) return;
        if (isEnable) {
            var index = indexInSelection(gameData);
            if (index < 0) {
                selectList.add(gameData);
            } else {
                selectList.remove(index);
            }
            refreshSelectionView();
        } else {
            if (isStockListShown()) {
                stockViewModel.setTempGameData(gameData);
                navController.navigate(R.id.stockGameFragment);
                stockViewModel.isHideFAB.set(true);
            }
        }
    }

    // region Selection of games
    // Games are told apart by the folder they are in: the same game may be installed twice,
    // and InnerGameData.equals does not look at the folder.
    private static String folderKey(InnerGameData data) {
        return data == null || data.gameDir == null ? null : data.gameDir.getUri().toString();
    }

    private int indexInSelection(InnerGameData data) {
        var key = folderKey(data);
        for (int i = 0; i < selectList.size(); i++) {
            var other = selectList.get(i);
            if (other == data || (key != null && key.equals(folderKey(other)))) return i;
        }
        return -1;
    }

    /** Asked by the rows of the list each time they are drawn. */
    public boolean isSelected(InnerGameData data) {
        return isEnable && indexInSelection(data) >= 0;
    }

    /**
     * The list was rebuilt (the games were scanned again, the screen came back): keep the
     * selected games that are still in it, as the new objects, and forget the others.
     */
    public void keepSelectionOf(java.util.List<InnerGameData> shown) {
        if (selectList.isEmpty()) return;
        var kept = new ArrayList<InnerGameData>();
        for (var data : shown) {
            if (indexInSelection(data) >= 0) kept.add(data);
        }
        selectList.clear();
        selectList.addAll(kept);
    }

    private void refreshSelectionView() {
        if (mRecyclerView != null
                && mRecyclerView.getAdapter() instanceof StockGamesRecycler adapter) {
            adapter.refreshSelection();
        }
    }
    // endregion Selection of games

    @Override
    public void onDialogDestroy(DialogFragment dialog) {
        stockViewModel.isHideFAB.set(false);
    }

    @Override
    public void onDialogPositiveClick(DialogFragment dialog) {
        if (Objects.equals(dialog.getTag() , "infoDialogFragment")) {
            stockViewModel.showDialogEdit();
        }
    }

    @Override
    public void onDialogNeutralClick(DialogFragment dialog) {
        if (Objects.equals(dialog.getTag() , "infoDialogFragment")) {
            stockViewModel.playGame();
        }
    }

    @Override
    public void onDialogListClick(DialogFragment dialog, int which) {
        if (Objects.equals(dialog.getTag() , "selectDialogFragment")) {
            stockViewModel.outputIntObserver.setValue(which);
        }
    }

    @Override
    public void onClickEditButton() {
        stockViewModel.showDialogEdit();
    }

    @Override
    public void onClickPlayButton() {
        stockViewModel.playGame();
    }

    @Override
    public void onClickDownloadButton() {
        // TODO: 19.07.2023 Release this
    }

    public void onLongItemClick() {
        if (isEnable) {
            return;
        }
        var callback = new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode mode , Menu menu) {
                mode.getMenuInflater().inflate(R.menu.menu_delete, menu);
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode , Menu menu) {
                isEnable = true;
                return true;
            }

            @SuppressLint("NonConstantResourceId")
            @Override
            public boolean onActionItemClicked(ActionMode mode , MenuItem item) {
                int itemId = item.getItemId();
                switch (itemId) {
                    case R.id.delete_game -> {
                        // Keep the selected games intact until the user explicitly confirms.
                        new androidx.appcompat.app.AlertDialog.Builder(StockActivity.this)
                                .setTitle(R.string.deleteGameTitle)
                                .setMessage(getString(R.string.deleteGamesConfirm, selectList.size()))
                                .setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                                    // Snapshot the selection before leaving contextual action mode.
                                    var gamesToDelete = new ArrayList<>(selectList);
                                    for (var data : gamesToDelete) {
                                        CompletableFuture
                                                .supplyAsync(() -> deleteDirectory(data.gameDir) , Io.FILES)
                                                .whenComplete((deleted , ex) -> runOnUiThread(() -> {
                                                    stockViewModel.refreshGameData();
                                                    if (ex != null) {
                                                        showErrorDialog("Error: " + "\\n" + ex);
                                                    } else if (!Boolean.TRUE.equals(deleted)) {
                                                        showErrorDialog(getString(R.string.deleteGameFailed)
                                                                .replace("-GAMENAME-" , String.valueOf(data.title)));
                                                    }
                                                }));
                                    }
                                    actionMode.finish();
                                })
                                .show();
                    }
                    case R.id.select_all -> {
                        var displayed = stockViewModel.getDisplayedGames();
                        if (selectList.size() == displayed.size()) {
                            selectList.clear();
                        } else {
                            selectList.clear();
                            selectList.addAll(displayed);
                        }
                        refreshSelectionView();
                    }
                }
                return true;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
                actionMode = null;
                isEnable = false;
                selectList.clear();
                refreshSelectionView();
                stockViewModel.isHideFABMenu.set(true);
                mFAB.show();
            }
        };

        stockViewModel.isHideFABMenu.set(true);
        mFAB.hide();
        actionMode = startSupportActionMode(callback);
    }

    @Override
    public void onScrolled(RecyclerView recyclerView , int dx , int dy) {
        // TODO: 14.09.2023 NEED TO REWORK
//        if (!isEnable) {
//            if (dy > 0 || dy < 0 && mFAB.isShown()) {
//                stockViewModel.isHideMenu.set(true);
//                mFAB.hide();
//            }
//        }
    }

    @Override
    public void onScrollStateChanged(RecyclerView recyclerView , int newState) {
        // TODO: 14.09.2023 NEED TO REWORK
//        if (!isEnable) {
//            if (newState == RecyclerView.SCROLL_STATE_IDLE) {
//                stockViewModel.isHideMenu.set(false);
//                mFAB.show();
//            }
//        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (fabMenuCallback != null && stockViewModel != null) {
            stockViewModel.isHideFABMenu.removeOnPropertyChangedCallback(fabMenuCallback);
        }
        if (fabShapeAnimator != null) fabShapeAnimator.cancel();
        Log.i(TAG , "Stock Activity destroyed");
    }

    @Override
    public void onResume() {
        super.onResume();
        if (reloadSettingsOnResume) {
            reloadSettingsOnResume = false;
            loadSettings();
        }

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(false);
        }

        stockViewModel.refreshIntGamesDirectory();
        // The list is the start destination of the graph, so it is already on the stack.
        // Return to it instead of pushing one more copy on every resume.
        var destination = navController.getCurrentDestination();
        if (destination != null && destination.getId() != R.id.stockRecyclerFragment) {
            navController.popBackStack(R.id.stockRecyclerFragment , false);
            stockViewModel.isHideFAB.set(false);
        }
    }

    @Override
    protected void onTitleChanged(CharSequence title , int color) {
        super.onTitleChanged(title , color);
        com.questwave.player.helpers.utils.TopBar.setTitle(this , title);
    }

    /**
     * The + button: a rounded square with a plus while the menu is closed, a circle with a cross
     * in the secondary colours while it is open.
     */
    private void updateFabLook(boolean animate) {
        if (mFAB == null) return;
        boolean open = !stockViewModel.isHideFABMenu.get();
        float d = getResources().getDisplayMetrics().density;
        mFAB.setImageResource(open ? R.drawable.baseline_close_24 : R.drawable.baseline_add_24);
        mFAB.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                com.google.android.material.color.MaterialColors.getColor(mFAB , open
                        ? com.google.android.material.R.attr.colorSecondaryContainer
                        : androidx.appcompat.R.attr.colorPrimary)));
        mFAB.setImageTintList(android.content.res.ColorStateList.valueOf(
                com.google.android.material.color.MaterialColors.getColor(mFAB , open
                        ? com.google.android.material.R.attr.colorOnSecondaryContainer
                        : com.google.android.material.R.attr.colorOnPrimary)));
        float to = (open ? 36f : 24f) * d;
        if (fabShapeAnimator != null) fabShapeAnimator.cancel();
        if (!animate) {
            mFAB.setShapeAppearanceModel(mFAB.getShapeAppearanceModel().withCornerSize(to));
            return;
        }
        float from = (open ? 24f : 36f) * d;
        fabShapeAnimator = android.animation.ValueAnimator.ofFloat(from , to);
        fabShapeAnimator.setDuration(220);
        fabShapeAnimator.addUpdateListener(a -> mFAB.setShapeAppearanceModel(
                mFAB.getShapeAppearanceModel().withCornerSize((float) a.getAnimatedValue())));
        fabShapeAnimator.start();
    }

    private void showPermissionMessage(@androidx.annotation.StringRes int message) {
        // After the screen is laid out: the themed snackbar cannot be built inside the
        // permission callback on some devices.
        var content = findViewById(android.R.id.content);
        if (content == null) return;
        content.post(() -> ViewUtil.showSnackBar(content , getString(message)));
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        var search = menu.findItem(R.id.action_search);
        if (search != null) search.setVisible(libraryHasGames);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        var inflater = getMenuInflater();
        inflater.inflate(R.menu.menu_stock, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        var itemId = item.getItemId();
        if (itemId == R.id.menu_options) {
            showSettings();
            return true;
        } else if (itemId == R.id.action_search) {
            var searchView = (androidx.appcompat.widget.SearchView) item.getActionView();
            if (searchView != null) {
                searchView.setOnQueryTextListener(new androidx.appcompat.widget.SearchView.OnQueryTextListener() {
                    @Override
                    public boolean onQueryTextSubmit(String query) {
                        return false;
                    }

                    @Override
                    public boolean onQueryTextChange(String newText) {
                        filter(newText);
                        return false;
                    }
                });
            }
        }
        return false;
    }

    private void showSettings() {
        reloadSettingsOnResume = true;
        var intent = new Intent(this, SettingsActivity.class);
        startActivity(intent);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return super.onKeyDown(keyCode, event);
    }

    private void filter(String text){
        var gameData = stockViewModel.getSortedGames();
        var filteredList = new ArrayList<InnerGameData>();
        for (var item : gameData) {
            if (item.title.toLowerCase(Locale.getDefault())
                    .contains(text.toLowerCase(Locale.getDefault()))) {
                filteredList.add(item);
            }
        }
        // Always show the result, also when nothing matches.
        stockViewModel.setGameDataList(filteredList);
    }
}