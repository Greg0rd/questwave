package com.questwave.player.ui.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import com.questwave.player.R;
import com.questwave.player.helpers.utils.ImageStyle;
import com.questwave.player.helpers.utils.ThemeUtil;

public class SettingsController {

    public int typeface;
    public int fontSize;
    public int backColor;
    public int textColor;
    public int linkColor;
    public int customWidthImage;
    public int customHeightImage;
    public int binaryPrefixes;
    public float actionsHeightRatio;
    public boolean isSoundEnabled;
    public boolean isUseAutoWidth;
    public boolean isUseAutoHeight;
    public boolean isUseSeparator;
    public boolean isUseGameFont;
    public boolean isUseAutoscroll;
    public boolean isUseExecString;
    public boolean isUseImmersiveMode;
    public boolean isUseGameTextColor;
    public boolean isUseGameBackgroundColor;
    public boolean isUseGameLinkColor;
    public boolean isUseFullscreenImages;
    public boolean isUseImageDebug;
    public boolean isUseMusicDebug;
    public String language;

    private static SettingsController INSTANCE;

    @NonNull
    public static SettingsController newInstance(Context context) {
        if (INSTANCE == null) {
            INSTANCE = new SettingsController();
        }

        return from(context, PreferenceManager.getDefaultSharedPreferences(context));
    }

    public Typeface getTypeface() {
        return switch (typeface) {
            case 1 -> Typeface.SANS_SERIF;
            case 2 -> Typeface.SERIF;
            case 3 -> Typeface.MONOSPACE;
            default -> Typeface.DEFAULT;
        };
    }

    @NonNull
    private static SettingsController from(@NonNull Context context,
                                           @NonNull SharedPreferences preferences) {
        SettingsController settingsController = new SettingsController();
        settingsController.typeface = Integer.parseInt(preferences.getString("typeface", "0"));
        settingsController.fontSize = Integer.parseInt(preferences.getString("fontSize", "12"));
        settingsController.binaryPrefixes = Integer.parseInt(preferences.getString("binPref","1000"));
        settingsController.actionsHeightRatio = parseActionsHeightRatio(preferences.getString("actsHeight", "1/4"));
        settingsController.isUseAutoscroll = preferences.getBoolean("autoscroll", false);
        settingsController.isUseExecString = preferences.getBoolean("execString", false);
        settingsController.isUseImageDebug = preferences.getBoolean("debugImage", false);
        settingsController.isUseMusicDebug = preferences.getBoolean("debugMusic", false);
        settingsController.isUseSeparator = preferences.getBoolean("separator", false);
        settingsController.isUseGameFont = preferences.getBoolean("useGameFont", false);
        settingsController.isUseImmersiveMode = preferences.getBoolean("immersiveMode", true);
        settingsController.isSoundEnabled = preferences.getBoolean("sound", false);
        settingsController.language = preferences.getString("lang", "ru");
        imageSettings(settingsController, preferences);
        colorSettings(context, settingsController , preferences);
        return settingsController;
    }

    private static void colorSettings (@NonNull Context context,
                                       @NonNull SettingsController settingsController,
                                       @NonNull SharedPreferences preferences) {
        settingsController.isUseGameTextColor = preferences.getBoolean("useGameTextColor", true);
        settingsController.textColor = preferences.getInt("textColor", ThemeUtil.themedColor(context, R.color.def_text_color));
        settingsController.isUseGameBackgroundColor = preferences.getBoolean("useGameBackgroundColor", true);
        settingsController.backColor = preferences.getInt("backColor", ThemeUtil.themedColor(context, R.color.def_back_color));
        settingsController.isUseGameLinkColor = preferences.getBoolean("useGameLinkColor", true);
        settingsController.linkColor = preferences.getInt("linkColor", ThemeUtil.themedColor(context, R.color.def_link_color));
    }

    private static void imageSettings (@NonNull SettingsController settingsController,
                                       @NonNull SharedPreferences preferences) {
        settingsController.isUseAutoWidth = preferences.getBoolean("autoWidth", true);
        settingsController.customWidthImage = ImageStyle.parseSize(preferences.getString("customWidth", null));
        settingsController.isUseAutoHeight = preferences.getBoolean("autoHeight", true);
        settingsController.customHeightImage = ImageStyle.parseSize(preferences.getString("customHeight", null));
        settingsController.isUseFullscreenImages = preferences.getBoolean("fullScreenImage", false);
    }

    private static float parseActionsHeightRatio(@NonNull String str) {
        return switch (str) {
            case "1/5" -> 0.2f;
            case "1/4" -> 0.25f;
            case "1/3" -> 0.33f;
            case "1/2" -> 0.5f;
            case "2/3" -> 0.67f;
            // An old or unknown stored value must not crash the game screen: use the default.
            default -> 0.25f;
        };
    }
}
