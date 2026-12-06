package com.questwave.player.helpers.utils;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.preference.PreferenceManager;

import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The look of the app: light, dark or "as in the system", and optional dynamic colours
 * (Android 12+). Both are chosen in the settings.
 */
public final class ThemeUtil {
    public static final String KEY_THEME = "theme";
    public static final String KEY_DYNAMIC_COLORS = "dynamicColors";

    public static final String THEME_SYSTEM = "system";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_DARK = "dark";

    /** Raised when a change needs every open screen to be created again. */
    private static volatile int epoch;

    // DynamicColors checks its precondition for every Activity. Keep the preference in memory
    // so that this lifecycle callback never performs SharedPreferences/file-system work.
    private static volatile boolean dynamicColorsEnabled;
    private static SharedPreferences.OnSharedPreferenceChangeListener dynamicColorsListener;

    private ThemeUtil() {
    }

    public static int nightModeOf(@Nullable String value) {
        if (THEME_LIGHT.equals(value)) return AppCompatDelegate.MODE_NIGHT_NO;
        if (THEME_DARK.equals(value)) return AppCompatDelegate.MODE_NIGHT_YES;
        return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    }

    /** Sets the night mode saved in the settings. Does nothing when it is already in place. */
    public static void applySavedNightMode(@NonNull Context context) {
        var mode = nightModeOf(prefs(context).getString(KEY_THEME, THEME_SYSTEM));
        if (AppCompatDelegate.getDefaultNightMode() != mode) {
            AppCompatDelegate.setDefaultNightMode(mode);
        }
    }

    public static boolean isDynamicColorsEnabled(@NonNull Context context) {
        return dynamicColorsEnabled;
    }

    /** Whether the screen is dark now, with the chosen theme taken into account. */
    public static boolean isNight(@NonNull Context context) {
        return switch (AppCompatDelegate.getDefaultNightMode()) {
            case AppCompatDelegate.MODE_NIGHT_YES -> true;
            case AppCompatDelegate.MODE_NIGHT_NO -> false;
            default -> (context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        };
    }

    /** A colour resource as it looks in the current theme (light or dark values). */
    public static int themedColor(@NonNull Context context, @ColorRes int colorRes) {
        var configuration = new Configuration(context.getResources().getConfiguration());
        configuration.uiMode = (configuration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (isNight(context) ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        return context.createConfigurationContext(configuration).getColor(colorRes);
    }

    /**
     * Applies dynamic colours to one screen again. A screen that sets its theme itself after it
     * was created (the splash screen does) loses the colours that were applied before.
     */
    public static void applyDynamicColors(@NonNull Activity activity) {
        DynamicColors.applyToActivityIfAvailable(activity, dynamicColorsOptions());
    }

    private static DynamicColorsOptions dynamicColorsOptions() {
        return new DynamicColorsOptions.Builder()
                .setPrecondition((activity, theme) -> dynamicColorsEnabled)
                .build();
    }

    /** Called when something changes how every screen has to be drawn. */
    public static void requestRecreate() {
        epoch++;
    }

    /**
     * Installs dynamic colours and the recreation of screens that were opened before a theme
     * change. Called once from {@code Application.onCreate()}.
     */
    public static void install(@NonNull Application application) {
        applySavedNightMode(application);

        SharedPreferences preferences = prefs(application);
        dynamicColorsEnabled = preferences.getBoolean(KEY_DYNAMIC_COLORS, false);
        dynamicColorsListener = (sharedPreferences, key) -> {
            if (KEY_DYNAMIC_COLORS.equals(key)) {
                dynamicColorsEnabled = sharedPreferences.getBoolean(KEY_DYNAMIC_COLORS, false);
            }
        };
        preferences.registerOnSharedPreferenceChangeListener(dynamicColorsListener);

        DynamicColors.applyToActivitiesIfAvailable(application, dynamicColorsOptions());
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            private final Map<Activity, Integer> seen = new WeakHashMap<>();

            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
                seen.put(activity, epoch);
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                var created = seen.get(activity);
                if (created != null && created != epoch) {
                    seen.put(activity, epoch);
                    activity.recreate();
                }
            }

            @Override
            public void onActivityStarted(@NonNull Activity activity) {
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
                seen.remove(activity);
            }
        });
    }

    private static SharedPreferences prefs(@NonNull Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }
}
