package com.questwave.player.ui.settings.pref;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.preference.EditTextPreference;
import androidx.preference.PreferenceViewHolder;

import com.questwave.player.R;

/** A text preference that shows its value as a tonal pill ("400 px") at the end of the row. */
public class PillEditTextPreference extends EditTextPreference {

    public PillEditTextPreference(@NonNull Context context , AttributeSet attrs) {
        super(context , attrs);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        var pill = holder.findViewById(R.id.valuePill);
        if (pill instanceof TextView text) {
            var value = getText();
            text.setText(value == null || value.isEmpty()
                    ? "" : getContext().getString(R.string.valuePx , value));
            text.setAlpha(isEnabled() ? 1f : 0.38f);
        }
    }
}
