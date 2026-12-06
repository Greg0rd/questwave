package com.questwave.player.ui.settings;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.webkit.WebView;
import android.widget.LinearLayout;

import androidx.lifecycle.ViewModelProvider;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import com.questwave.player.BuildConfig;
import com.questwave.player.QuestwaveApplication;
import com.questwave.player.R;
import com.questwave.player.helpers.utils.ThemeUtil;
import com.questwave.player.helpers.utils.ViewUtil;
import com.questwave.player.ui.dialogs.SettingsDialogFrag;

import java.util.Objects;

public class SettingsFragment extends PreferenceFragmentCompat
        implements SharedPreferences.OnSharedPreferenceChangeListener  {

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.settings, rootKey);
        // The hub is titled "Settings", every nested section by its own name.
        var screenTitle = rootKey == null ? null : getPreferenceScreen().getTitle();
        requireActivity().setTitle(screenTitle != null ? screenTitle : getString(R.string.settingsTitle));

        var viewModel =
                new ViewModelProvider(requireActivity()).get(SettingsViewModel.class);

        var customWidthImagePref = findPreference("customWidth");
        if (customWidthImagePref != null) {
            customWidthImagePref.setEnabled(!viewModel.getSettingsController().isUseAutoWidth);
        }
        var customHeightImagePref = findPreference("customHeight");
        if (customHeightImagePref != null) {
            customHeightImagePref.setEnabled(!viewModel.getSettingsController().isUseAutoHeight);
        }

        var textColorPref = findPreference("textColor");
        if (textColorPref != null) {
            textColorPref.setSummary(getString(R.string.textBackLinkColorSum)
                    .replace("-VALUE-", hex(ThemeUtil.themedColor(requireContext(), R.color.def_text_color))));
            textColorPref.setEnabled(!viewModel.getSettingsController().isUseGameTextColor);
        }
        var backColorPref = findPreference("backColor");
        if (backColorPref != null) {
            backColorPref.setSummary(getString(R.string.textBackLinkColorSum)
                    .replace("-VALUE-", hex(ThemeUtil.themedColor(requireContext(), R.color.def_back_color))));
            backColorPref.setEnabled(!viewModel.getSettingsController().isUseGameBackgroundColor);
        }
        var linkColorPref = findPreference("linkColor");
        if (linkColorPref != null) {
            linkColorPref.setSummary(getString(R.string.textBackLinkColorSum)
                    .replace("-VALUE-", hex(ThemeUtil.themedColor(requireContext(), R.color.def_link_color))));
            linkColorPref.setEnabled(!viewModel.getSettingsController().isUseGameLinkColor);
        }
        var dynamicPref = findPreference("dynamicColors");
        if (dynamicPref != null) {
            dynamicPref.setVisible(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S);
        }
        var versionPref = findPreference("showVersion");
        if (versionPref != null) {
            versionPref.setTitle(getString(R.string.extendedName)
                    .replace("-VERSION-", BuildConfig.VERSION_NAME));
            versionPref.setSummaryProvider(preference -> {
                var application = (QuestwaveApplication) requireActivity().getApplication();
                var libQspProxy = application.getLibQspProxy();
                try {
                    var compileDateTime = libQspProxy.getCompiledDateTime();
                    var versionQSP = libQspProxy.getVersionQSP();
                    return compileDateTime+"\n"+versionQSP;
                } catch (NullPointerException ex) {
                    return null;
                }
            });
        }

        Preference.OnPreferenceClickListener listener = preference -> {
            switch (preference.getKey()) {
                case "showAbout" -> {
                    var linearLayout = new LinearLayout(getContext());
                    linearLayout.setOrientation(LinearLayout.VERTICAL);
                    var linLayoutParam =
                            new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.MATCH_PARENT);
                    linearLayout.setLayoutParams(linLayoutParam);
                    var lpView =
                            new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT);
                    var webView = new WebView(requireContext());
                    webView.loadDataWithBaseURL(
                            "",
                            viewModel.formationAboutDesc(requireContext()),
                            "text/html",
                            "utf-8",
                            "");
                    webView.setLayoutParams(lpView);
                    linearLayout.addView(webView);
                    var dialogFrag = new SettingsDialogFrag();
                    dialogFrag.setView(linearLayout);
                    dialogFrag.show(getParentFragmentManager(), "settingsDialogFragment");
                    return true;
                }
            }
            return false;
        };

        var aboutPref = findPreference("showAbout");
        if (aboutPref != null)
            aboutPref.setOnPreferenceClickListener(listener);
    }

    private static String hex(int color) {
        return String.format(java.util.Locale.ROOT , "#%06x" , color & 0xFFFFFF);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getPreferenceScreen().getSharedPreferences() != null) {
            getPreferenceScreen().getSharedPreferences()
                    .registerOnSharedPreferenceChangeListener(this);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (getPreferenceScreen().getSharedPreferences() != null) {
            getPreferenceScreen().getSharedPreferences()
                    .unregisterOnSharedPreferenceChangeListener(this);
        }
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        if (Objects.equals(key , ThemeUtil.KEY_THEME)) {
            // Changing the night mode recreates the open screens by itself.
            ThemeUtil.applySavedNightMode(requireContext());
        } else if (Objects.equals(key , ThemeUtil.KEY_DYNAMIC_COLORS)) {
            ThemeUtil.requestRecreate();
            requireActivity().recreate();
        } else if (Objects.equals(key , "lang")) {
            ViewUtil.showSnackBar(getView(), getString(R.string.closeToApply));
        } else if (Objects.equals(key , "debugLog")) {
            ViewUtil.showSnackBar(getView(), getString(R.string.restartToApply));
        } else if (key.equals("binPref")) {
            ViewUtil.showSnackBar(getView(), getString(R.string.settingsEffect));
        }
    }
}