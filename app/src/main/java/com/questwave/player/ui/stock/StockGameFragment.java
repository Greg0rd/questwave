package com.questwave.player.ui.stock;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import com.questwave.player.R;
import com.questwave.player.databinding.FragmentStockGameBinding;
import com.questwave.player.model.libQP.QspEngine;

public class StockGameFragment extends StockPatternFragment {

    private FragmentStockGameBinding fragmentStockGameBinding;
    private StockViewModel stockViewModel;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater , @Nullable ViewGroup container , @Nullable Bundle savedInstanceState) {
        fragmentStockGameBinding = FragmentStockGameBinding.inflate(getLayoutInflater());
        stockViewModel = new ViewModelProvider(requireActivity())
                .get(StockViewModel.class);
        if (stockViewModel.getTempGameData() != null) {
            var appCompatActivity = ((AppCompatActivity) requireActivity());
            if (appCompatActivity.getSupportActionBar() != null) {
                appCompatActivity.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            }
            fragmentStockGameBinding.setViewModel(stockViewModel);
        }
        return fragmentStockGameBinding.getRoot();
    }

    @Override
    public void onResume() {
        super.onResume();
        // The engine may have been changed while the game screen was open (retry on the
        // old engine after an error).
        if (fragmentStockGameBinding != null && stockViewModel != null
                && stockViewModel.getTempGameData() != null) {
            fragmentStockGameBinding.engineToggle.check(
                    stockViewModel.getGameEngine() == QspEngine.QSP_5_7_0
                            ? R.id.engineOld : R.id.engineNew);
        }
    }

    @Override
    public void onViewCreated(@NonNull View view , @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view , savedInstanceState);
        if (stockViewModel.getTempGameData() == null) {
            // Restored by the system after the selected game was lost: leave this page.
            view.post(() -> {
                if (isAdded()) {
                    NavHostFragment.findNavController(this)
                            .popBackStack(R.id.stockGameFragment , true);
                }
            });
            return;
        }
        fragmentStockGameBinding.editButton.setOnClickListener(view1 -> listener.onClickEditButton());
        fragmentStockGameBinding.playButton.setOnClickListener(view2 -> listener.onClickPlayButton());
        var engineToggle = fragmentStockGameBinding.engineToggle;
        engineToggle.check(stockViewModel.getGameEngine() == QspEngine.QSP_5_7_0
                ? R.id.engineOld : R.id.engineNew);
        engineToggle.addOnButtonCheckedListener((group , checkedId , isChecked) -> {
            if (!isChecked) return;
            stockViewModel.setGameEngine(checkedId == R.id.engineOld
                    ? QspEngine.QSP_5_7_0 : QspEngine.QSP_5_9_5);
        });
        fragmentStockGameBinding.downloadButton.setOnClickListener(view3 -> listener.onClickDownloadButton());
    }
}
