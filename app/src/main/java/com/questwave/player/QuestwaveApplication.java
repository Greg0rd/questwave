package com.questwave.player;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.util.Log;

import androidx.documentfile.provider.DocumentFile;
import androidx.preference.PreferenceManager;

import com.questwave.player.helpers.diagnostics.CrashReport;
import com.questwave.player.helpers.diagnostics.QuestLog;
import com.questwave.player.helpers.utils.AppLocaleUtil;
import com.questwave.player.helpers.utils.Io;
import com.questwave.player.helpers.utils.ThemeUtil;
import com.questwave.player.model.libQP.LibQpProxy;
import com.questwave.player.model.libQP.LibQpProxyImpl;
import com.questwave.player.model.service.AudioPlayer;
import com.questwave.player.model.service.GameContentResolver;
import com.questwave.player.model.service.HtmlProcessor;

import java.io.File;

public class QuestwaveApplication extends Application {

    public static final int INSTALL_GAME_NOTIFICATION_ID = 1800;

    public static final int POST_INSTALL_GAME_NOTIFICATION_ID = 1801;

    public static final String CHANNEL_INSTALL_GAME = "com.questwave.player.channel.install_game";

    private final GameContentResolver gameContentResolver = new GameContentResolver();
    private final HtmlProcessor htmlProcessor = new HtmlProcessor();
    private final AudioPlayer audioPlayer = new AudioPlayer();
    private final LibQpProxyImpl libQspProxy = new LibQpProxyImpl(this, gameContentResolver, htmlProcessor, audioPlayer);

    private static final String TAG = "QuestwaveApplication";
    private static final String STATE_PREFS = "questwave_state";
    private static final String KEY_ROOT_URI = "custom_root_uri";

    private DocumentFile customRootDir;
    private boolean rootFolderRestored;

    @Override
    public void onCreate() {
        super.onCreate();
        applySavedAppLanguage();
        ThemeUtil.install(this);
        // The log is off by default in every build; the setting "Write a log" turns it on.
        if (QuestLog.isEnabledInSettings(this)) {
            CrashReport.install(this);
            QuestLog.start(this);
        }
        createNotificationChannels();
        // Picasso creates its cache folder on the first use; do not do that while the list
        // of games is being drawn.
        Io.FILES.execute(() -> com.squareup.picasso.Picasso.get());
    }

    private void applySavedAppLanguage() {
        // On Android 13+ the framework locale can be set before any Activity exists.
        // Older versions use AppCompat's auto-stored locale after Activity.onCreate().
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        try {
            var language = PreferenceManager.getDefaultSharedPreferences(this)
                    .getString("lang" , "ru");
            AppLocaleUtil.applyPreferredLanguage(this , language);
        } catch (RuntimeException ex) {
            Log.w(TAG , "Could not apply the saved app language" , ex);
        }
    }

    public void setCustomRootFolder(DocumentFile customRootDir) {
        this.customRootDir = customRootDir;
        rootFolderRestored = true;
        saveRootFolder(customRootDir);
        QuestLog.event("Stock", "Root folder selected: "
                + (customRootDir == null ? null : customRootDir.getUri()));
    }

    public GameContentResolver getGameContentResolver() {
        return gameContentResolver;
    }

    public HtmlProcessor getHtmlProcessor() {
        return htmlProcessor;
    }

    public AudioPlayer getAudioPlayer() {
        return audioPlayer;
    }

    public LibQpProxy getLibQspProxy() {
        return libQspProxy;
    }

    public DocumentFile getCustomRootDir() {
        if (customRootDir == null && !rootFolderRestored) {
            rootFolderRestored = true;
            customRootDir = restoreRootFolder();
        }
        return customRootDir;
    }

    /** Remembers the chosen folder with the games, so it survives a restart of the process. */
    private void saveRootFolder(DocumentFile dir) {
        try {
            var prefs = getSharedPreferences(STATE_PREFS, MODE_PRIVATE);
            if (dir == null) {
                prefs.edit().remove(KEY_ROOT_URI).apply();
                return;
            }
            var uri = dir.getUri();
            if (DocumentsContract.isTreeUri(uri)) {
                // The picker gives ".../tree/<id>/document/<id>"; the grant belongs to ".../tree/<id>".
                uri = DocumentsContract.buildTreeDocumentUri(
                        uri.getAuthority(), DocumentsContract.getTreeDocumentId(uri));
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (SecurityException | IllegalArgumentException ex) {
                    Log.w(TAG, "The folder permission cannot be kept: " + uri, ex);
                    QuestLog.error("Stock", "The folder permission cannot be kept: " + uri, ex);
                }
            }
            prefs.edit().putString(KEY_ROOT_URI, uri.toString()).apply();
        } catch (RuntimeException ex) {
            Log.w(TAG, "Cannot remember the games folder", ex);
        }
    }

    /** Returns the remembered folder, or null if there is none or it is no longer accessible. */
    private DocumentFile restoreRootFolder() {
        try {
            var prefs = getSharedPreferences(STATE_PREFS, MODE_PRIVATE);
            var saved = prefs.getString(KEY_ROOT_URI, null);
            if (saved == null) return null;
            var uri = Uri.parse(saved);
            DocumentFile result = null;
            if ("file".equals(uri.getScheme())) {
                var dir = uri.getPath() == null ? null : new File(uri.getPath());
                if (dir != null && dir.isDirectory()) result = DocumentFile.fromFile(dir);
            } else {
                for (var permission : getContentResolver().getPersistedUriPermissions()) {
                    if (permission.getUri().equals(uri)
                            && permission.isReadPermission() && permission.isWritePermission()) {
                        result = DocumentFile.fromTreeUri(this, uri);
                        break;
                    }
                }
            }
            if (result == null) {
                prefs.edit().remove(KEY_ROOT_URI).apply();
            }
            QuestLog.event("Stock", "Root folder restored: " + (result == null ? "none (" + saved + ")" : saved));
            return result;
        } catch (RuntimeException ex) {
            Log.w(TAG, "Cannot restore the games folder", ex);
            return null;
        }
    }

    public void createNotificationChannels() {
        var notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        var importance = NotificationManager.IMPORTANCE_LOW;

        var name = getString(R.string.channelInstallGame);
        var channel =  new NotificationChannel(CHANNEL_INSTALL_GAME, name, importance);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            channel.setAllowBubbles(true);
        }
        notificationManager.createNotificationChannel(channel);

    }
}