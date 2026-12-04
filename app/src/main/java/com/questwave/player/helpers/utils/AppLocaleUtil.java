package com.questwave.player.helpers.utils;

import android.app.LocaleManager;
import android.content.Context;
import android.os.Build;
import android.os.LocaleList;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

/** Applies the preferred app language without replacing an equivalent regional locale. */
public final class AppLocaleUtil {

    private AppLocaleUtil() {
    }

    public static void applyPreferredLanguage(@NonNull Context context,
                                              @Nullable String language) {
        if (language == null || language.isBlank()) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            var localeManager = context.getSystemService(LocaleManager.class);
            if (localeManager == null) return;

            var appLocales = localeManager.getApplicationLocales();
            if (!appLocales.isEmpty()) {
                if (language.equalsIgnoreCase(appLocales.get(0).getLanguage())) {
                    return;
                }
            } else {
                var systemLocales = localeManager.getSystemLocales();
                if (!systemLocales.isEmpty()
                        && language.equalsIgnoreCase(systemLocales.get(0).getLanguage())) {
                    // Persist the equivalent system locale (including its region) before
                    // the first Activity is created, avoiding an unnecessary recreation.
                    localeManager.setApplicationLocales(new LocaleList(systemLocales.get(0)));
                    return;
                }
            }

            localeManager.setApplicationLocales(LocaleList.forLanguageTags(language));
            return;
        }

        // On Android 12 and earlier AppCompat owns per-app locale storage.
        // This is called from StockActivity after its onCreate() has started.
        var appLocales = AppCompatDelegate.getApplicationLocales();
        if (!appLocales.isEmpty()) {
            if (language.equalsIgnoreCase(appLocales.get(0).getLanguage())) {
                return;
            }
        } else {
            var systemLocales = context.getResources().getConfiguration().getLocales();
            if (!systemLocales.isEmpty()
                    && language.equalsIgnoreCase(systemLocales.get(0).getLanguage())) {
                return;
            }
        }

        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language));
    }
}
