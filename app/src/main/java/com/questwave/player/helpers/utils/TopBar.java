package com.questwave.player.helpers.utils;

import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.ActionMenuView;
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
        // Where the system puts the buttons depends on the device, so the bar is lined up by
        // what is really on the screen after every layout.
        toolbar.addOnLayoutChangeListener((v , l , t , r , b , ol , ot , or , ob) -> align(toolbar));
    }

    public static void setTitle(AppCompatActivity activity , @Nullable CharSequence title) {
        TextView view = activity.findViewById(R.id.barTitle);
        if (view != null) view.setText(title);
    }

    private static final float CIRCLE_DP = 40f;
    private static final float EDGE_DP = 16f;
    private static final float TITLE_GAP_DP = 16f;

    /**
     * Lines the bar up with the cards below it: the round buttons are 16 dp from the screen
     * edges, the title is 16 dp from the back button and the middle of its letters is on the
     * middle line of the buttons. Measured from the views as they were laid out, so it does not
     * depend on how the toolbar treats insets and fonts on a given device.
     */
    private static void align(Toolbar bar) {
        float d = bar.getResources().getDisplayMetrics().density;
        float circle = CIRCLE_DP * d;
        View nav = null;
        ActionMenuView menu = null;
        for (int i = 0; i < bar.getChildCount(); i++) {
            var child = bar.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            if (child instanceof ActionMenuView m) menu = m;
            else if (child instanceof ImageButton) nav = child;
        }
        var title = bar.findViewById(R.id.barTitle) instanceof TextView t ? t : null;

        float navShift = 0f;
        if (nav != null && nav.getWidth() > 0) {
            float circleLeft = nav.getLeft() + Math.max(0f , (nav.getWidth() - circle) / 2f);
            navShift = bar.getPaddingLeft() + EDGE_DP * d - circleLeft;
            nav.setTranslationX(navShift);
        }
        if (menu != null && menu.getChildCount() > 0) {
            View last = null;
            for (int i = 0; i < menu.getChildCount(); i++) {
                var c = menu.getChildAt(i);
                if (c.getVisibility() == View.VISIBLE && (last == null || c.getRight() > last.getRight())) last = c;
            }
            if (last != null) {
                float circleRight = menu.getLeft() + last.getRight()
                        - Math.max(0f , (last.getWidth() - circle) / 2f);
                float target = bar.getWidth() - bar.getPaddingRight() - EDGE_DP * d;
                menu.setTranslationX(target - circleRight);
            }
        }
        if (title == null || title.getBaseline() < 0) return;

        float titleLeft = bar.getPaddingLeft() + EDGE_DP * d
                + (nav != null ? circle + TITLE_GAP_DP * d : 0f);
        title.setTranslationX(titleLeft - title.getLeft());

        float refCentre = Float.NaN;
        if (nav != null && nav.getHeight() > 0) {
            refCentre = (nav.getTop() + nav.getBottom()) / 2f;
        } else if (menu != null && menu.getChildCount() > 0) {
            var c = menu.getChildAt(0);
            refCentre = menu.getTop() + (c.getTop() + c.getBottom()) / 2f;
        }
        if (Float.isNaN(refCentre)) return;
        var paint = title.getPaint();
        var bounds = new android.graphics.Rect();
        paint.getTextBounds("Н" , 0 , 1 , bounds);
        float capHeight = bounds.height();
        paint.getTextBounds("н" , 0 , 1 , bounds);
        float letters = (capHeight + bounds.height()) / 2f;
        float lettersCentre = title.getTop() + title.getBaseline() - letters / 2f;
        title.setTranslationY(refCentre - lettersCentre);
    }
}
