package com.questwave.player.helpers.utils;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

/** Applies the preferred app language only when it differs from the effective locale. */
public final class AppLocaleUtil {

    private AppLocaleUtil() {
    }

    public static void applyPreferredLanguage(@NonNull Context context,
                                              @Nullable String language) {
        if (language == null || language.isBlank()) {
            return;
        }

        var appLocales = AppCompatDelegate.getApplicationLocales();
        if (!appLocales.isEmpty()) {
            if (language.equalsIgnoreCase(appLocales.get(0).getLanguage())) {
                return;
            }
        } else {
            var systemLocales = context.getResources().getConfiguration().getLocales();
            if (!systemLocales.isEmpty()
                    && language.equalsIgnoreCase(systemLocales.get(0).getLanguage())) {
                // Preserve the user's app-language choice independently of future system
                // language changes, while retaining the exact active locale (for example,
                // ru-RU instead of replacing it with the less specific ru).
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(
                        systemLocales.get(0).toLanguageTag()));
                return;
            }
        }

        AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags(language));
    }
}
