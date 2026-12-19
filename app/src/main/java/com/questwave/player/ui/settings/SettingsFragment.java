package com.questwave.player.ui.settings;

import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.os.Bundle;
import android.webkit.WebView;
import android.widget.LinearLayout;

import androidx.lifecycle.ViewModelProvider;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.jaredrummler.android.colorpicker.ColorPanelView;
import com.questwave.player.BuildConfig;
import com.questwave.player.QuestwaveApplication;
import com.questwave.player.R;
import com.questwave.player.helpers.utils.BuildDateUtil;
import com.questwave.player.helpers.utils.ColorUtil;
import com.questwave.player.helpers.utils.ThemeUtil;
import com.questwave.player.helpers.utils.WindowInsetsUtil;
import com.questwave.player.helpers.utils.ViewUtil;
import com.questwave.player.ui.dialogs.SettingsDialogFrag;
import com.questwave.player.ui.settings.pref.AboutHeroPreference;

import java.util.Objects;

public class SettingsFragment extends PreferenceFragmentCompat
        implements SharedPreferences.OnSharedPreferenceChangeListener  {

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.settings, rootKey);
        unreserveIconSpace(getPreferenceScreen());

        var viewModel =
                new ViewModelProvider(requireActivity()).get(SettingsViewModel.class);

        var textColorPref = findPreference("textColor");
        if (textColorPref != null) {
            textColorPref.setSummary(getString(R.string.textBackLinkColorSum)
                    .replace("-VALUE-", ColorUtil.getHexColor(ThemeUtil.themedColor(requireContext(), R.color.def_text_color))));
        }
        var backColorPref = findPreference("backColor");
        if (backColorPref != null) {
            backColorPref.setSummary(getString(R.string.textBackLinkColorSum)
                    .replace("-VALUE-", ColorUtil.getHexColor(ThemeUtil.themedColor(requireContext(), R.color.def_back_color))));
        }
        var linkColorPref = findPreference("linkColor");
        if (linkColorPref != null) {
            linkColorPref.setSummary(getString(R.string.textBackLinkColorSum)
                    .replace("-VALUE-", ColorUtil.getHexColor(ThemeUtil.themedColor(requireContext(), R.color.def_link_color))));
        }
        var dynamicPref = findPreference("dynamicColors");
        if (dynamicPref != null) {
            dynamicPref.setVisible(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S);
        }
        var versionPref = findPreference("showVersion");
        if (versionPref != null) {
            versionPref.setTitle(getString(R.string.aboutAppVersion, BuildConfig.VERSION_NAME));
            versionPref.setSummaryProvider(preference -> engineInfo());
        }

        Preference.OnPreferenceClickListener listener = preference -> {
            switch (preference.getKey()) {
                case "showVersion" -> {
                    copyVersionInfo();
                    return true;
                }
                case "showAbout" -> {
                    var linearLayout = new LinearLayout(getContext());
                    linearLayout.setOrientation(LinearLayout.VERTICAL);
                    int pad = (int) (24 * getResources().getDisplayMetrics().density);
                    linearLayout.setPadding(pad , pad , pad , pad);
                    var linLayoutParam =
                            new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.MATCH_PARENT);
                    linearLayout.setLayoutParams(linLayoutParam);
                    var lpView =
                            new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT);
                    var webView = new WebView(requireContext());
                    webView.getSettings().setBlockNetworkLoads(true);
                    webView.loadDataWithBaseURL(
                            "",
                            viewModel.formationAboutDesc(requireContext() , requireView()),
                            "text/html",
                            "utf-8",
                            "");
                    webView.setBackgroundColor(android.graphics.Color.TRANSPARENT);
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
        if (versionPref != null)
            versionPref.setOnPreferenceClickListener(listener);
    }

    /** Engine version and build date for the version row; the date is shown in the local style. */
    private String engineInfo() {
        var application = (QuestwaveApplication) requireActivity().getApplication();
        var libQspProxy = application.getLibQspProxy();
        try {
            var compileDateTime = BuildDateUtil.localize(
                    libQspProxy.getCompiledDateTime(), java.util.Locale.getDefault());
            return getString(R.string.aboutEngineInfo, libQspProxy.getVersionQSP() + " / "
                    + com.questwave.player.model.libQP.QspEngine.QSP_5_7_0.version(), compileDateTime);
        } catch (NullPointerException ex) {
            return null;
        }
    }

    /** Puts the app and engine versions on the clipboard, e.g. to paste into a bug report. */
    private void copyVersionInfo() {
        var context = requireContext();
        var text = "Questwave " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")";
        var info = engineInfo();
        if (info != null) text += "\n" + info;
        var clipboard = (android.content.ClipboardManager)
                context.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                getString(R.string.aboutTitle), text));
        ViewUtil.showSnackBar(getView(), getString(R.string.aboutVersionCopied));
    }


    @Override
    public void onViewCreated(@androidx.annotation.NonNull View view ,
                              @androidx.annotation.Nullable Bundle savedInstanceState) {
        super.onViewCreated(view , savedInstanceState);
        // The rows are drawn as rounded cards of their own, no divider lines between them.
        setDivider(null);
        setDividerHeight(0);
        var list = getListView();
        list.setClipToPadding(false);
        float d = getResources().getDisplayMetrics().density;
        list.setPadding(0 , (int) (8 * d) , 0 , (int) (32 * d));
        setUpSegmentedList();
        WindowInsetsUtil.applyBottomSystemBarInsetToList(list);
    }

    private static void unreserveIconSpace(PreferenceGroup group) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            var child = group.getPreference(i);
            child.setIconSpaceReserved(false);
            if (child instanceof PreferenceGroup inner && !(child instanceof PreferenceScreen)) {
                unreserveIconSpace(inner);
            }
        }
    }

    /**
     * Segmented list: every group of preferences is a card with big outer and small inner
     * corners; icons sit in coloured rounded tiles. Done on the rows as they appear on screen,
     * with the same flat order the preference adapter uses.
     */
    private void setUpSegmentedList() {
        var list = getListView();
        final float d = getResources().getDisplayMetrics().density;
        list.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(@androidx.annotation.NonNull android.graphics.Rect outRect ,
                                       @androidx.annotation.NonNull View view ,
                                       @androidx.annotation.NonNull RecyclerView parent ,
                                       @androidx.annotation.NonNull RecyclerView.State state) {
                outRect.set((int) (16 * d) , (int) (2 * d) , (int) (16 * d) , 0);
            }
        });
        list.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
            @Override
            public void onChildViewAttachedToWindow(@androidx.annotation.NonNull View child) {
                var screen = getPreferenceScreen();
                if (screen == null) return;
                var flat = new java.util.ArrayList<Preference>();
                flatten(screen , flat);
                int position = list.getChildAdapterPosition(child);
                if (position < 0 || position >= flat.size()) return;
                var pref = flat.get(position);
                if (pref instanceof PreferenceCategory || pref instanceof AboutHeroPreference) return;
                var prev = position > 0 ? flat.get(position - 1) : null;
                var next = position + 1 < flat.size() ? flat.get(position + 1) : null;
                boolean first = prev == null || prev.getParent() != pref.getParent();
                boolean last = next == null || next.getParent() != pref.getParent();
                styleRow(child , pref , first , last , position);
            }

            @Override
            public void onChildViewDetachedFromWindow(@androidx.annotation.NonNull View child) {
            }
        });
    }

    /** The visible preferences in the order of the adapter rows. */
    private static void flatten(PreferenceGroup group , java.util.List<Preference> out) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            var child = group.getPreference(i);
            if (!child.isVisible()) continue;
            out.add(child);
            if (child instanceof PreferenceGroup inner && !(child instanceof PreferenceScreen)) {
                flatten(inner , out);
            }
        }
    }

    private void styleRow(View view , Preference pref ,
                          boolean first , boolean last , int position) {
        float d = view.getResources().getDisplayMetrics().density;
        float outer = 24 * d;
        float inner = 4 * d;
        float top = first ? outer : inner;
        float bottom = last ? outer : inner;
        float[] radii = {top , top , top , top , bottom , bottom , bottom , bottom};

        int fill = MaterialColors.getColor(view , com.google.android.material.R.attr.colorSurfaceContainer);
        int ripple = MaterialColors.getColor(view , androidx.appcompat.R.attr.colorControlHighlight);
        var shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadii(radii);
        var mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadii(radii);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple) , shape , mask));

        // Keep row dimensions consistent for one-line and two-line preferences.
        int horizontalPadding = Math.round(16 * d);
        // The row layout already has 16 dp above and below the text.
        int verticalPadding = 0;
        view.setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding);
        view.setMinimumHeight(Math.round(68 * d));

        // Titles may use two lines instead of being cut off.
        if (view.findViewById(android.R.id.title) instanceof android.widget.TextView title) {
            title.setSingleLine(false);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }

        var icon = view.findViewById(android.R.id.icon);
        if (icon instanceof ImageView image) {
            if (pref.getIcon() == null) {
                image.setBackground(null);
                image.setImageTintList(null);
                image.setPadding(0 , 0 , 0 , 0);
            } else {
                int[] roles = tileRoles(pref.getKey());
                var tile = new GradientDrawable();
                tile.setColor(MaterialColors.getColor(view , roles[0]));
                tile.setCornerRadius(12 * d);
                image.setBackground(tile);
                image.setImageTintList(ColorStateList.valueOf(MaterialColors.getColor(view , roles[1])));

                // Fixed 40 dp tile with a 24 dp glyph.
                var iconParams = image.getLayoutParams();
                if (iconParams != null) {
                    iconParams.width = Math.round(40 * d);
                    iconParams.height = Math.round(40 * d);
                    image.setLayoutParams(iconParams);
                }
                int pad = Math.round(8 * d);
                image.setPadding(pad , pad , pad , pad);
                image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            }
            image.setAlpha(pref.isEnabled() ? 1f : 0.38f);
        }

        // ColorPreferenceCompat draws its selected color in a ColorPanelView widget.
        setColorPreviewAlpha(view, pref.isEnabled() ? 1f : 0.38f);
    }

    /** Every icon sits in the same calm tonal tile, so the colours follow the theme. */
    private static int[] tileRoles(String key) {
        return new int[]{com.google.android.material.R.attr.colorSecondaryContainer ,
                com.google.android.material.R.attr.colorOnSecondaryContainer};
    }

    private static void setColorPreviewAlpha(View view, float alpha) {
        if (view instanceof ColorPanelView panel) {
            // A thin outline keeps a swatch visible when it is close to the card colour.
            panel.setBorderColor(MaterialColors.getColor(view ,
                    com.google.android.material.R.attr.colorOutline));
            view.setAlpha(alpha);
        } else if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                setColorPreviewAlpha(group.getChildAt(i), alpha);
            }
        }
    }

    /** Re-apply icon and swatch alpha after a dependent switch changes. */
    private void refreshVisibleRows() {
        var list = getListView();
        var screen = getPreferenceScreen();
        if (list == null || screen == null) return;
        var flat = new java.util.ArrayList<Preference>();
        flatten(screen, flat);
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            int position = list.getChildAdapterPosition(child);
            if (position < 0 || position >= flat.size()) continue;
            Preference pref = flat.get(position);
            if (pref instanceof PreferenceCategory || pref instanceof AboutHeroPreference) continue;
            Preference prev = position > 0 ? flat.get(position - 1) : null;
            Preference next = position + 1 < flat.size() ? flat.get(position + 1) : null;
            boolean first = prev == null || prev.getParent() != pref.getParent();
            boolean last = next == null || next.getParent() != pref.getParent();
            styleRow(child, pref, first, last, position);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        // The hub is titled "Settings", every nested section by its own name. Set on every
        // resume: coming back from a section reuses this fragment without creating it again.
        var screenTitle = getPreferenceScreen().getKey() != null
                ? getPreferenceScreen().getTitle() : null;
        requireActivity().setTitle(screenTitle != null ? screenTitle : getString(R.string.settingsTitle));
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
        } else if ("useGameTextColor".equals(key)
                || "useGameBackgroundColor".equals(key)
                || "useGameLinkColor".equals(key)
                || "useGameFont".equals(key)
                || "autoWidth".equals(key)
                || "autoHeight".equals(key)) {
            // Preference dependencies update the row; refresh the custom icon and swatch alpha.
            getListView().post(this::refreshVisibleRows);
        } else if (Objects.equals(key , "lang")) {
            ViewUtil.showSnackBar(getView(), getString(R.string.closeToApply));
        } else if (Objects.equals(key , "debugLog")) {
            ViewUtil.showSnackBar(getView(), getString(R.string.restartToApply));
        } else if (key.equals("binPref")) {
            ViewUtil.showSnackBar(getView(), getString(R.string.settingsEffect));
        }
    }
}