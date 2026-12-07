package com.questwave.player.ui.settings.pref;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.preference.ListPreference;
import androidx.preference.PreferenceViewHolder;

import com.questwave.player.R;

/** A list preference that shows the chosen value as a tonal pill at the end of the row. */
public class PillListPreference extends ListPreference {

    public PillListPreference(@NonNull Context context , AttributeSet attrs) {
        super(context , attrs);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        var pill = holder.findViewById(R.id.valuePill);
        if (pill instanceof TextView text) {
            var entry = getEntry();
            text.setText(entry != null ? entry : "");
            text.setAlpha(isEnabled() ? 1f : 0.38f);
        }
    }
}
