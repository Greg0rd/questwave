package com.questwave.player.ui.stock;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;

import com.questwave.player.R;
import com.questwave.player.databinding.FragmentRecyclerBinding;
import com.questwave.player.dto.stock.InnerGameData;
import com.questwave.player.helpers.adapters.RecyclerItemClickListener;

import java.util.ArrayList;
import java.util.Objects;

public class StockRecyclerFragment extends StockPatternFragment {

    private StockViewModel stockViewModel;
    private RecyclerView mRecyclerView;
    private View emptyState;

    Observer<ArrayList<InnerGameData>> gameData = gameData -> {
        // Keep the adapter that is already shown: the diff then updates only the rows that
        // changed, and the list keeps its scroll position (a new adapter reset it).
        var adapter = mRecyclerView.getAdapter() instanceof StockGamesRecycler existing
                ? existing : new StockGamesRecycler(requireActivity());
        var activity = stockViewModel.activityObservableField.get();
        if (activity != null) {
            // The selection belongs to the activity: it outlives this adapter.
            activity.keepSelectionOf(gameData);
            adapter.setSelectionChecker(activity::isSelected);
        }
        adapter.submitList(gameData);
        // "No games yet" only when the library is really empty, not for a search without hits.
        if (emptyState != null) {
            var all = stockViewModel.getSortedGames();
            emptyState.setVisibility(gameData.isEmpty() && (all == null || all.isEmpty())
                    ? View.VISIBLE : View.GONE);
        }
        if (mRecyclerView.getAdapter() != adapter) mRecyclerView.setAdapter(adapter);
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater ,
                             @Nullable ViewGroup container ,
                             @Nullable Bundle savedInstanceState) {
        com.questwave.player.databinding.FragmentRecyclerBinding recyclerBinding =
                FragmentRecyclerBinding.inflate(inflater);
        mRecyclerView = recyclerBinding.shareRecyclerView;
        emptyState = recyclerBinding.emptyState;
        recyclerBinding.emptyAddButton.setOnClickListener(v -> {
            var fab = requireActivity().findViewById(R.id.stockFAB);
            if (fab != null) fab.performClick();
        });
        stockViewModel = new ViewModelProvider(requireActivity())
                .get(StockViewModel.class);
        stockViewModel.getGameData().observe(getViewLifecycleOwner(), gameData);
        Objects.requireNonNull(stockViewModel.activityObservableField.get())
                .setRecyclerView(mRecyclerView);
        return recyclerBinding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view , @Nullable Bundle savedInstanceState) {
        mRecyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView , int dx , int dy) {
                listener.onScrolled(recyclerView, dx, dy);
            }
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView , int newState) {
                listener.onScrollStateChanged(recyclerView, newState);
            }
        });
        mRecyclerView.addOnItemTouchListener(new RecyclerItemClickListener(
                requireContext() ,
                mRecyclerView ,
                new RecyclerItemClickListener.OnItemClickListener() {
                    @Override
                    public void onItemClick(View view , int position) {
                        listener.onItemClick(position);
                    }

                    @Override
                    public void onLongItemClick(View view , int position) {
                        listener.onLongItemClick();
                    }
                }));
    }
}
