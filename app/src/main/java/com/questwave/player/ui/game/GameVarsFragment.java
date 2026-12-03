package com.questwave.player.ui.game;

import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.questwave.player.helpers.utils.ViewUtil;

public class GameVarsFragment extends Fragment {

    private WebView varsDescView;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater ,
                             @Nullable ViewGroup container ,
                             @Nullable Bundle savedInstanceState) {
        var viewModel = new ViewModelProvider(requireActivity()).get(GameViewModel.class);
        varsDescView = new WebView(requireContext());
        varsDescView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT ,
                ViewGroup.LayoutParams.MATCH_PARENT));
        varsDescView.setBackgroundColor(viewModel.getBackgroundColor());
        varsDescView = viewModel.getDefaultWebClient(varsDescView);
        // The same hook as on the main tab: HtmlProcessor adds img.onClickImage(...) to
        // every picture when fullscreen images are on, so it must exist on this page too.
        varsDescView.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void onClickImage(String src) {
                var path = viewModel.getImageAbsolutePath(src);
                if (path != null) viewModel.showPicture(path);
            }
        } , "img");
        viewModel.getControllerObserver().observe(getViewLifecycleOwner() , settingsController -> {
            varsDescView.setBackgroundColor(viewModel.getBackgroundColor());
            varsDescView.refreshDrawableState();
        });
        viewModel.getVarsDescObserver().observe(getViewLifecycleOwner() , desc ->
                varsDescView.loadDataWithBaseURL(
                        "file:///" ,
                        desc ,
                        "text/html" ,
                        "UTF-8" ,
                        null));
        var layout = new LinearLayout(requireContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT ,
                ViewGroup.LayoutParams.MATCH_PARENT));
        layout.setGravity(Gravity.CENTER);
        layout.addView(varsDescView);
        return layout;
    }

    @Override
    public void onDestroyView() {
        ViewUtil.releaseWebView(varsDescView , "img");
        varsDescView = null;
        super.onDestroyView();
    }
}
