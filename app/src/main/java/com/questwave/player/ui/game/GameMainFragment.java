package com.questwave.player.ui.game;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;


import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintSet;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;

import com.questwave.player.R;
import com.questwave.player.databinding.FragmentGameMainBinding;
import com.questwave.player.helpers.adapters.RecyclerItemClickListener;
import com.questwave.player.helpers.utils.ViewUtil;

public class GameMainFragment extends Fragment {

    private GameViewModel viewModel;
    private ConstraintLayout layoutTop;
    private WebView mainDescView;
    private View separatorView;
    private RecyclerView actionsView;

    private final Runnable onScroll = new Runnable() {
        @Override
        public void run() {
            if (!isAdded() || mainDescView == null) return;
            if (mainDescView.getContentHeight()
                    * getResources().getDisplayMetrics().density
                    >= mainDescView.getScrollY()) {
                mainDescView.scrollBy(0 , mainDescView.getHeight());
            }
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater ,
                             @Nullable ViewGroup container ,
                             @Nullable Bundle savedInstanceState) {
        com.questwave.player.databinding.FragmentGameMainBinding gameMainBinding =
                FragmentGameMainBinding.inflate(getLayoutInflater());
        viewModel = new ViewModelProvider(requireActivity()).get(GameViewModel.class);
        gameMainBinding.setGameViewModel(viewModel);
        // The data binding sets the WebViewClient (which serves the game pictures) on the
        // next frame, but a recreated fragment gets the saved page from the observer below
        // at once. Without this the first page after a rotation was loaded with no client,
        // and its pictures failed with ERR_ACCESS_DENIED.
        gameMainBinding.executePendingBindings();

        layoutTop = gameMainBinding.layoutTop;
        layoutTop.setBackgroundColor(viewModel.getBackgroundColor());
        var constraintSet = new ConstraintSet();
        constraintSet.clone(layoutTop);
        constraintSet.setVerticalWeight(R.id.main_desc , 1.0f - (viewModel.getSettingsController().actionsHeightRatio));
        constraintSet.setVerticalWeight(R.id.actions , (viewModel.getSettingsController().actionsHeightRatio));
        constraintSet.applyTo(layoutTop);

        separatorView = gameMainBinding.separator;
        if (viewModel.getSettingsController().isUseSeparator) {
            separatorView.setBackgroundColor(viewModel.getBackgroundColor());
        } else {
            separatorView.setBackgroundColor(
                    requireContext().getColor(R.color.materialcolorpicker__grey));
        }

        // WebView
        mainDescView = gameMainBinding.mainDesc;
        mainDescView.setBackgroundColor(viewModel.getBackgroundColor());
        mainDescView.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void onClickImage(String src) {
                var path = viewModel.getImageAbsolutePath(src);
                if (path != null) viewModel.showPicture(path);
            }
        } , "img");
        if (viewModel.getSettingsController().isUseAutoscroll) {
            mainDescView.postDelayed(onScroll , 300);
        }
        viewModel.getMainDescObserver().observe(getViewLifecycleOwner() , desc ->
                mainDescView.loadDataWithBaseURL(
                        "file:///" ,
                        desc ,
                        "text/html" ,
                        "UTF-8" ,
                        null));

        // RecyclerView
        actionsView = gameMainBinding.actions;
        actionsView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        viewModel.getActionObserver().observe(getViewLifecycleOwner() , actions -> {
            actionsView.setBackgroundColor(viewModel.getBackgroundColor());
            actionsView.setAdapter(actions);
        });

        // Settings
        viewModel.getControllerObserver().observe(getViewLifecycleOwner() , settingsController -> {
            if (settingsController.isUseSeparator) {
                separatorView.setBackgroundColor(viewModel.getBackgroundColor());
            } else {
                separatorView.setBackgroundColor(
                        requireContext().getColor(R.color.materialcolorpicker__grey));
            }

            constraintSet.clone(layoutTop);
            constraintSet.setVerticalWeight(R.id.main_desc , 1.0f - (settingsController.actionsHeightRatio));
            constraintSet.setVerticalWeight(R.id.actions , (settingsController.actionsHeightRatio));
            constraintSet.applyTo(layoutTop);

            layoutTop.setBackgroundColor(viewModel.getBackgroundColor());
            mainDescView.setBackgroundColor(viewModel.getBackgroundColor());
            actionsView.setBackgroundColor(viewModel.getBackgroundColor());
            gameMainBinding.getRoot().refreshDrawableState();
        });
        return gameMainBinding.getRoot();
    }

    @Override
    public void onDestroyView() {
        mainDescView.removeCallbacks(onScroll);
        // The adapter belongs to the view model; the views must not outlive this screen.
        actionsView.setAdapter(null);
        ViewUtil.releaseWebView(mainDescView , "img");
        mainDescView = null;
        actionsView = null;
        layoutTop = null;
        separatorView = null;
        super.onDestroyView();
    }

    @Override
    public void onViewCreated(@NonNull View view , @Nullable Bundle savedInstanceState) {
        actionsView.addOnItemTouchListener(new RecyclerItemClickListener(
                requireContext() ,
                actionsView ,
                new RecyclerItemClickListener.OnItemClickListener() {
                    @Override
                    public void onItemClick(View view , int position) {
                        // The list the tapped row belongs to; the engine ignores the tap
                        // when the list has changed since.
                        var adapter = actionsView.getAdapter();
                        var shown = adapter instanceof GameItemRecycler recycler
                                ? recycler.getSource() : null;
                        viewModel.getLibQspProxy().onActionClicked(position , shown);
                    }

                    @Override
                    public void onLongItemClick(View view , int position) {

                    }
                }
        ));
    }
}
