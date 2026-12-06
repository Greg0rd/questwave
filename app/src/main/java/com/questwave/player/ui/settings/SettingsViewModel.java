package com.questwave.player.ui.settings;

import static com.questwave.player.helpers.utils.ColorUtil.getHexColor;
import static com.questwave.player.helpers.utils.ViewUtil.getFontStyle;

import android.app.Application;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.databinding.ObservableField;
import androidx.lifecycle.AndroidViewModel;

import com.questwave.player.R;

public class SettingsViewModel extends AndroidViewModel {

    private static final String ABOUT_TEMPLATE =
            """
            <html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1">
            <style type="text/css">
            body{margin: 0; padding: 0; color: QSPTEXTCOLOR; background-color: QSPBACKCOLOR; max-width: 100%; font-size: QSPFONTSIZE; font-family: QSPFONTSTYLE; }
            a{color: QSPLINKCOLOR; }
            a:link{color: QSPLINKCOLOR; }
            table{font-size: QSPFONTSIZE; font-family: QSPFONTSTYLE; }
            </style></head><body>REPLACETEXT</body></html>
            """;

    public ObservableField<SettingsActivity> settingsActivityObservableField = new ObservableField<>();

    public SettingsViewModel(@NonNull Application application) {
        super(application);
    }

    public SettingsController getSettingsController() {
        return SettingsController.newInstance(getApplication());
    }

    public String formationAboutDesc(@NonNull Context context , @NonNull android.view.View themeView) {
        return ABOUT_TEMPLATE
                .replace("QSPFONTSTYLE", getFontStyle(getSettingsController().getTypeface()))
                .replace("QSPFONTSIZE", Integer.toString(getSettingsController().fontSize))
                .replace("QSPTEXTCOLOR", getHexColor(com.google.android.material.color.MaterialColors.getColor(themeView , com.google.android.material.R.attr.colorOnSurface)))
                .replace("QSPBACKCOLOR", "transparent")
                .replace("QSPLINKCOLOR", getHexColor(com.google.android.material.color.MaterialColors.getColor(themeView , androidx.appcompat.R.attr.colorPrimary)))
                .replace("REPLACETEXT", context.getString(R.string.appDescription)
                        + context.getString(R.string.appCredits));
    }
}