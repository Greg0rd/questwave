package com.questwave.player.helpers.utils;

import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.questwave.player.R;
import com.questwave.player.helpers.utils.WindowInsetsUtil;

/** The shared top bar (layout view_top_bar) of the library and the settings screens. */
public final class TopBar {

    private TopBar() {
    }

    /** Makes the bar of the screen the action bar and shows the activity title in it. */
    public static void attach(AppCompatActivity activity) {
        Toolbar toolbar = activity.findViewById(R.id.toolbar);
        if (toolbar == null) return;
        activity.setSupportActionBar(toolbar);
        WindowInsetsUtil.applyTopSystemBarInset(toolbar);
        var actionBar = activity.getSupportActionBar();
        if (actionBar != null) {
            // The title is drawn by our own view, so it lines up with the round buttons.
            actionBar.setDisplayShowTitleEnabled(false);
        }
        setTitle(activity , activity.getTitle());
    }

    public static void setTitle(AppCompatActivity activity , @Nullable CharSequence title) {
        TextView view = activity.findViewById(R.id.barTitle);
        if (view != null) view.setText(title);
    }
}
