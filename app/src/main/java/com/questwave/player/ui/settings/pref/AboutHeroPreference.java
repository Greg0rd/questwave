package com.questwave.player.ui.settings.pref;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.questwave.player.BuildConfig;
import com.questwave.player.R;

/** The card at the top of the About screen. It is not clickable and shows the app version. */
public class AboutHeroPreference extends Preference {

    public AboutHeroPreference(@NonNull Context context , AttributeSet attrs) {
        super(context , attrs);
        setSelectable(false);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        holder.itemView.setClickable(false);
        if (holder.findViewById(R.id.aboutVersionBadge) instanceof TextView badge) {
            badge.setText(getContext().getString(R.string.aboutVersionBadge , BuildConfig.VERSION_NAME));
        }
    }
}
