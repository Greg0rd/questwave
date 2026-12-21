package com.questwave.player.helpers;

import android.annotation.SuppressLint;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageView;

import androidx.core.content.res.ResourcesCompat;
import androidx.databinding.BindingAdapter;

import com.squareup.picasso.Callback;
import com.squareup.picasso.Picasso;

import com.questwave.player.R;
import com.questwave.player.helpers.diagnostics.WebDiagnostics;
import com.questwave.player.helpers.utils.MediaSource;

import java.io.File;

public class Bind {
    @SuppressLint("SetJavaScriptEnabled")
    @BindingAdapter({"setWebViewClient"})
    public static void setWebViewClient(WebView view, WebViewClient client) {
        var webViewSettings = view.getSettings();
        webViewSettings.setAllowFileAccess(true);
        webViewSettings.setAllowContentAccess(false);
        webViewSettings.setJavaScriptEnabled(true);
        webViewSettings.setUseWideViewPort(true);
        view.setWebViewClient(client);
        WebDiagnostics.attach(view);
    }

    @BindingAdapter({"imageUrl"})
    public static void loadImage(ImageView view, String imageUrl) {
        if (imageUrl != null && !imageUrl.isEmpty()) {
            if (view.getId() == R.id.imageBox) {
                WebDiagnostics.imageDialog(imageUrl);
                MediaSource.resolve(view.getContext() , imageUrl , uri ->
                        Picasso.get()
                        .load(uri)
                        .into(view , new Callback() {
                            @Override
                            public void onSuccess() {
                                WebDiagnostics.imageDialogResult(imageUrl , null);
                            }

                            @Override
                            public void onError(Exception e) {
                                WebDiagnostics.imageDialogResult(imageUrl , e);
                            }
                        }));
            } else {
                Picasso.get()
                        .load(imageUrl)
                        .fit()
                        .into(view);
            }
        } else {
            var drawable = ResourcesCompat.getDrawable(
                    view.getContext().getResources() ,
                    R.drawable.baseline_broken_image_24 , null
            );
            view.setImageDrawable(drawable);
        }
    }
}
