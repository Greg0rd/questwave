package com.questwave.player.ui.settings;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;

import com.questwave.player.R;
import com.questwave.player.helpers.utils.TopBar;
import com.questwave.player.helpers.utils.WindowInsetsUtil;


public class SettingsActivity extends AppCompatActivity
        implements PreferenceFragmentCompat.OnPreferenceStartScreenCallback {

    private NavController navController;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowInsetsUtil.enableEdgeToEdge(this);
        setContentView(R.layout.activity_settings);
        TopBar.attach(this);

        if (getSupportActionBar() != null ) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setDisplayShowHomeEnabled(true);
        }

        var navFragment = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.settingsFragHost);
        if (navFragment != null) {
            navController = navFragment.getNavController();
        }

        var settingsViewModel = new ViewModelProvider(this)
                .get(SettingsViewModel.class);
        settingsViewModel.settingsActivityObservableField.set(this);

    }

    @Override
    protected void onTitleChanged(CharSequence title , int color) {
        super.onTitleChanged(title , color);
        TopBar.setTitle(this , title);
    }

    /** Opens a nested settings section as a new screen on top of the hub. */
    @Override
    public boolean onPreferenceStartScreen(@androidx.annotation.NonNull PreferenceFragmentCompat caller,
                                           @androidx.annotation.NonNull PreferenceScreen pref) {
        var args = new Bundle();
        args.putString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT, pref.getKey());
        navController.navigate(R.id.settingsFragment, args);
        return true;
    }

    @Override
    public boolean onSupportNavigateUp() {
        if (navController == null || !navController.navigateUp()) {
            finish();
        }
        return true;
    }
}

