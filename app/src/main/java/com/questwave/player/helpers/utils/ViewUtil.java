package com.questwave.player.helpers.utils;

import android.graphics.Typeface;
import android.view.View;

import androidx.annotation.NonNull;

import com.google.android.material.snackbar.Snackbar;

import org.jetbrains.annotations.Contract;

public final class ViewUtil {
    /**
     * Frees a WebView whose screen is gone: stops loading, drops the JavaScript interface
     * and the client (both reach back into the screen) and destroys it.
     * Call only for a WebView that this screen created and nothing else uses.
     */
    public static void releaseWebView(@androidx.annotation.Nullable android.webkit.WebView webView,
                                      @androidx.annotation.Nullable String jsInterfaceName) {
        if (webView == null) return;
        webView.stopLoading();
        if (jsInterfaceName != null) webView.removeJavascriptInterface(jsInterfaceName);
        webView.removeJavascriptInterface("qlog");
        webView.setWebViewClient(new android.webkit.WebViewClient());
        if (webView.getParent() instanceof android.view.ViewGroup parent) {
            parent.removeView(webView);
        }
        webView.destroy();
    }

    public static void showSnackBar(View view, String text) {
        Snackbar.make(view, text, Snackbar.LENGTH_SHORT).show();
    }

    @NonNull
    @Contract(pure = true)
    public static String getFontStyle(Typeface typeface) {
        if (Typeface.SANS_SERIF.equals(typeface)) {
            return "sans-serif";
        } else if (Typeface.SERIF.equals(typeface)) {
            return "serif";
        } else if (Typeface.MONOSPACE.equals(typeface)) {
            return "courier";
        } else if (Typeface.DEFAULT.equals(typeface)) {
            return "default";
        }
        return "default";
    }
}
