package com.questwave.player.ui.stock;

import android.content.Context;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.databinding.DataBindingUtil;
import androidx.recyclerview.widget.AsyncListDiffer;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.squareup.picasso.Picasso;

import com.questwave.player.R;
import com.questwave.player.databinding.ListItemGameBinding;
import com.questwave.player.dto.stock.InnerGameData;

import java.util.ArrayList;
import java.util.List;

public class StockGamesRecycler extends RecyclerView.Adapter<StockGamesRecycler.ViewHolder> {

    private static final Object SELECTION = new Object();

    private final Context context;
    // Says whether a game is selected for deleting. The rows ask it every time they are
    // drawn, so a recycled or recreated row always shows the right state.
    private java.util.function.Predicate<InnerGameData> selectionChecker = data -> false;
    private final AsyncListDiffer<InnerGameData> differ =
            new AsyncListDiffer<>(this , DIFF_CALLBACK);

    public InnerGameData getItem(int position) {
        return differ.getCurrentList().get(position);
    }

    public List<InnerGameData> getGameData() {
        return differ.getCurrentList();
    }

    @Override
    public int getItemCount() {
        return differ.getCurrentList().size();
    }

    private static final DiffUtil.ItemCallback<InnerGameData> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull InnerGameData oldItem , @NonNull InnerGameData newItem) {
                    return oldItem.id.equals(newItem.id)
                            && java.util.Objects.equals(oldItem.folderKey() , newItem.folderKey());
                }

                @Override
                public boolean areContentsTheSame(@NonNull InnerGameData oldItem , @NonNull InnerGameData newItem) {
                    return oldItem.equals(newItem);
                }
            };

    public void submitList(ArrayList<InnerGameData> innerGameData){
        differ.submitList(innerGameData);
    }

    public void setSelectionChecker(@NonNull java.util.function.Predicate<InnerGameData> checker) {
        this.selectionChecker = checker;
    }

    /** Redraws the selection of every row without rebinding the rest of it. */
    public void refreshSelection() {
        notifyItemRangeChanged(0 , getItemCount() , SELECTION);
    }

    private void applySelection(@NonNull ViewHolder holder , InnerGameData data) {
        var card = holder.card;
        if (card == null) return;
        if (selectionChecker.test(data)) {
            card.setCardBackgroundColor(com.google.android.material.color.MaterialColors
                    .getColor(card , com.google.android.material.R.attr.colorSecondaryContainer));
        } else {
            card.setCardBackgroundColor(holder.defaultCardColor);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder , int position ,
                                 @NonNull List<Object> payloads) {
        if (payloads.contains(SELECTION)) {
            applySelection(holder , getItem(position));
            return;
        }
        super.onBindViewHolder(holder , position , payloads);
    }

    public StockGamesRecycler(Context context) {
        this.context = context;
    }

    @NonNull
    @Override
    public StockGamesRecycler.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent,
                                                            int viewType) {
        var inflater = LayoutInflater.from(parent.getContext());
        ListItemGameBinding listItemGameBinding =
                DataBindingUtil.inflate(inflater, R.layout.list_item_game, parent, false);
        return new ViewHolder(listItemGameBinding);
    }

    @Override
    public void onBindViewHolder(@NonNull StockGamesRecycler.ViewHolder holder, int position) {
        holder.listItemGameBinding(getGameData().get(position));
        var gameData = getItem(position);

        // Every field is set on every bind: a recycled row must not show the previous game.
        var iconView = holder.listItemGameBinding.gameIcon;
        if (gameData.icon != null) {
            Picasso.get()
                    .load(Uri.parse(gameData.icon))
                    .fit()
                    .error(R.drawable.baseline_broken_image_24)
                    .into(iconView);
        } else {
            Picasso.get().cancelRequest(iconView);
            iconView.setImageDrawable(null);
        }

        var sizeView = holder.listItemGameBinding.gameSize;
        if (!gameData.getFileSize().isEmpty()) {
            sizeView.setText(context.getString(R.string.fileSize)
                    .replace("-SIZE-", gameData.getFileSize()));
            sizeView.setVisibility(android.view.View.VISIBLE);
        } else {
            // No empty line under the title: the title is centred next to the icon then.
            sizeView.setText("");
            sizeView.setVisibility(android.view.View.GONE);
        }
        applySelection(holder , gameData);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        ListItemGameBinding listItemGameBinding;
        final androidx.cardview.widget.CardView card;
        final android.content.res.ColorStateList defaultCardColor;

        ViewHolder(ListItemGameBinding listItemGameBinding){
            super(listItemGameBinding.getRoot());
            this.listItemGameBinding = listItemGameBinding;
            this.card = itemView.findViewWithTag("gameCardView");
            this.defaultCardColor = card == null ? null : card.getCardBackgroundColor();
        }

        public void listItemGameBinding(InnerGameData innerGameData) {
            listItemGameBinding.setInnerGameData(innerGameData);
            listItemGameBinding.executePendingBindings();
        }
    }
}

