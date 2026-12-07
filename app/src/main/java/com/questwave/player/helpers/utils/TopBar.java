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
        centreTitle(activity.findViewById(R.id.barTitle));
    }

    /**
     * Puts the optical middle of the title letters on the middle line of the round buttons.
     * A text view centres its line box, but letters sit above the middle of that box (room for
     * the descenders), so the title looked higher than the buttons. The shift is worked out
     * from the metrics of the font in use, so it fits any system font.
     */
    private static void centreTitle(@Nullable TextView view) {
        if (view == null) return;
        var paint = view.getPaint();
        var metrics = paint.getFontMetrics();
        var bounds = new android.graphics.Rect();
        paint.getTextBounds("Н" , 0 , 1 , bounds);
        float capHeight = bounds.height();
        paint.getTextBounds("н" , 0 , 1 , bounds);
        float xHeight = bounds.height();
        float letters = (capHeight + xHeight) / 2f;
        // Distance from the middle of the line box to the middle of the letters, going down.
        view.setTranslationY((metrics.ascent + metrics.descent) / 2f + letters / 2f);
    }

    public static void setTitle(AppCompatActivity activity , @Nullable CharSequence title) {
        TextView view = activity.findViewById(R.id.barTitle);
        if (view != null) view.setText(title);
    }
}
