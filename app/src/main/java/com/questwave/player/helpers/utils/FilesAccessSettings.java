package com.questwave.player.helpers.utils;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

/** Opens the settings where "all files access" is given to the app. */
public final class FilesAccessSettings {
    private static final String TAG = "FilesAccessSettings";

    private FilesAccessSettings() {
    }

    /**
     * Some firmwares lack a screen, so the next one is tried: the app's own switch, the list of
     * apps with such access, the app's details. Without any of them the app goes on working
     * through the chosen folder, so this never crashes it.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    public static void open(@NonNull Context activity) {
        var app = Uri.parse("package:" + activity.getPackageName());
        var screens = new Intent[]{
                new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION , app) ,
                new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION) ,
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS , app)
        };
        for (var screen : screens) {
            try {
                activity.startActivity(screen);
                return;
            } catch (RuntimeException ex) {
                // no such screen, or this app may not open it
                Log.w(TAG , "Cannot open " + screen.getAction() , ex);
            }
        }
    }
}
