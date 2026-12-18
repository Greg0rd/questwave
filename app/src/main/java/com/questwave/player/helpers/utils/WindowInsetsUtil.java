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
     * Like {@link #applyTopSystemBarInset}, but the top inset is only the status bar. A camera
     * cutout does not push the bar down: the game screen is drawn behind it, and in the
     * immersive mode (status bar hidden) the bar sits at the very top of the screen. Side
     * cutouts and bars are still kept clear.
     */
    public static void applyTopBarInsetIgnoringCutout(View view) {
        final int left = view.getPaddingLeft();
        final int top = view.getPaddingTop();
        final int right = view.getPaddingRight();
        final int bottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(left + safe.left, top + bars.top, right + safe.right, bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(view);
    }

    /**
     * Adds the navigation-bar and display-cutout insets under a bar that has its own
     * background (the bottom navigation of the game screen), so the bar fills the area behind
     * the transparent navigation bar. The keyboard is not counted: the bar stays where it is.
     */
    public static void applyBottomBarInset(View view) {
        final int left = view.getPaddingLeft();
        final int top = view.getPaddingTop();
        final int right = view.getPaddingRight();
        final int bottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(left + safe.left, top, right + safe.right, bottom + safe.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(view);
    }

    /** Keeps the content between the bars clear of side bars and cutouts (landscape). */
    public static void applySideInsets(View view) {
        final int left = view.getPaddingLeft();
        final int top = view.getPaddingTop();
        final int right = view.getPaddingRight();
        final int bottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(left + safe.left, top, right + safe.right, bottom);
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
