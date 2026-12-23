package com.questwave.player.ui.game;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Remembers an autosave that was asked for and has not reached the file yet. The engine may be
 * busy (a message on screen, a long script) when the system ends the process; the autosave file
 * then still holds an earlier moment, and the player has to be told so.
 */
final class AutosaveMark {

    private static final String FILE = "autosave";
    private static final String KEY = "notWritten";

    private AutosaveMark() {
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(FILE , Context.MODE_PRIVATE);
    }

    /** @return the mark of this request, to be handed to {@link #written} */
    @NonNull
    static String requested(@NonNull Context context , @Nullable String gameId) {
        var mark = gameId + "\n" + System.nanoTime();
        preferences(context).edit().putString(KEY , mark).apply();
        return mark;
    }

    /** A later request keeps its own mark until it is written itself. */
    static void written(@NonNull Context context , @NonNull String mark) {
        var preferences = preferences(context);
        if (mark.equals(preferences.getString(KEY , null))) {
            preferences.edit().remove(KEY).apply();
        }
    }

    /** @return whether the last autosave of this game never reached the file */
    static boolean isMissing(@NonNull Context context , @Nullable String gameId) {
        var mark = preferences(context).getString(KEY , null);
        return mark != null && mark.startsWith(gameId + "\n");
    }
}
