package com.classnote.app;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;

import com.classnote.app.data.local.AppPreferences;

public class ClassNoteApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        int mode = new AppPreferences(this).getThemeMode();
        int nightMode;
        if (mode == AppPreferences.THEME_DARK) {
            nightMode = AppCompatDelegate.MODE_NIGHT_YES;
        } else if (mode == AppPreferences.THEME_LIGHT) {
            nightMode = AppCompatDelegate.MODE_NIGHT_NO;
        } else {
            nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        }
        AppCompatDelegate.setDefaultNightMode(nightMode);
    }
}
