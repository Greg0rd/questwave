package com.questwave.player.helpers.utils;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.function.BooleanSupplier;

/**
 * Edge-to-edge helpers for the library and settings screens.
 *
 * Insets are added to the existing view padding/margins and are never consumed, so nested
 * fragments and controls can still react to the same window-inset dispatch.
 */
public final class WindowInsetsUtil {

    private WindowInsetsUtil() {
    }

    public static void enableEdgeToEdge(Activity activity) {
        Window window = activity.getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.setNavigationBarDividerColor(Color.TRANSPARENT);
        }
    }

    /** Adds the status-bar and display-cutout insets above a top app bar. */
    public static void applyTopSystemBarInset(View view) {
        final int left = view.getPaddingLeft();
        final int top = view.getPaddingTop();
        final int right = view.getPaddingRight();
        final int bottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(left + safe.left, top + safe.top, right + safe.right, bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(view);
    }

    /**
     * Insets of the game screen. Not in the immersive mode: the top bar goes under the status
     * bar, the bottom navigation under the navigation bar, the content between them keeps
     * clear of side bars and cutouts. In the immersive mode the bars are hidden and the camera
     * cutout is ignored on purpose, so the bars and the content take the whole screen.
     * Call {@link #refreshGameScreenInsets} after the mode is switched.
     */
    public static void applyGameScreenInsets(View topBar, View content, View bottomBar,
                                             BooleanSupplier immersive) {
        applyGameInset(topBar, immersive, true, false);
        applyGameInset(content, immersive, false, false);
        applyGameInset(bottomBar, immersive, false, true);
    }

    public static void refreshGameScreenInsets(View... views) {
        for (View view : views) ViewCompat.requestApplyInsets(view);
    }

    private static void applyGameInset(View view, BooleanSupplier immersive,
                                       boolean top, boolean bottom) {
        final int left = view.getPaddingLeft();
        final int topPad = view.getPaddingTop();
        final int right = view.getPaddingRight();
        final int bottomPad = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets safe = immersive.getAsBoolean() ? Insets.NONE : windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(left + safe.left, topPad + (top ? safe.top : 0),
                    right + safe.right, bottomPad + (bottom ? safe.bottom : 0));
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(view);
    }

    /**
     * Adds navigation-bar, display-cutout and IME insets to a fragment root. The existing
     * RecyclerView padding (for cards/FAB clearance) is retained.
     */
    public static void applyBottomSystemBarInset(View view) {
        final int left = view.getPaddingLeft();
        final int top = view.getPaddingTop();
        final int right = view.getPaddingRight();
        final int bottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            int imeBottom = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            int bottomInset = Math.max(safe.bottom, imeBottom);
            v.setPadding(left + safe.left, top, right + safe.right, bottom + bottomInset);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(view);
    }

    /**
     * Like {@link #applyBottomSystemBarInset} for a list that fills its fragment: the inset goes
     * into the list padding, so rows scroll under the transparent navigation bar instead of
     * stopping at a line above it. The list must have clipToPadding off.
     */
    public static void applyBottomSystemBarInsetToList(View list) {
        final int left = list.getPaddingLeft();
        final int top = list.getPaddingTop();
        final int right = list.getPaddingRight();
        final int bottom = list.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(list, (v, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            int imeBottom = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            int bottomInset = Math.max(safe.bottom, imeBottom);
            v.setPadding(left + safe.left, top, right + safe.right, bottom + bottomInset);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(list);
    }

    /** Moves the main FAB clear of the navigation bar/IME and any side display cutout. */
    public static void applyBottomAndEndInsetsToMargins(View view) {
        ViewGroup.LayoutParams rawParams = view.getLayoutParams();
        if (!(rawParams instanceof ViewGroup.MarginLayoutParams)) return;

        ViewGroup.MarginLayoutParams initialParams =
                (ViewGroup.MarginLayoutParams) rawParams;
        final int bottom = initialParams.bottomMargin;
        final int end = initialParams.getMarginEnd();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            int imeBottom = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            int bottomInset = Math.max(safe.bottom, imeBottom);
            boolean rtl = ViewCompat.getLayoutDirection(v) == ViewCompat.LAYOUT_DIRECTION_RTL;
            int endInset = rtl ? safe.left : safe.right;

            ViewGroup.LayoutParams current = v.getLayoutParams();
            if (current instanceof ViewGroup.MarginLayoutParams margins) {
                margins.bottomMargin = bottom + bottomInset;
                margins.setMarginEnd(end + endInset);
                v.setLayoutParams(margins);
            }
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(view);
    }
}
