package com.questwave.player.model.libQP;

import androidx.documentfile.provider.DocumentFile;

import java.util.ArrayList;

public class GameState {
    public final InterfaceConfiguration interfaceConfig = new InterfaceConfiguration();

    // The engine thread writes these fields and the main and WebView threads read them, so
    // every one is volatile. The lists are replaced as a whole and never changed in place.
    public volatile boolean gameRunning;
    public volatile String gameId;
    public volatile String gameTitle;
    public volatile DocumentFile gameDir;
    // The folder the game was started from. OPENQST may move gameDir into a subfolder, but
    // the save slots stay in the "saves" folder of the original game folder.
    public volatile DocumentFile saveRootDir;
    public volatile DocumentFile gameFile;
    public volatile String mainDesc = "";
    public volatile String varsDesc = "";
    public volatile ArrayList<QpListItem> actions = new ArrayList<>();
    public volatile ArrayList<QpListItem> objects = new ArrayList<>();
    public volatile ArrayList<QpMenuItem> menuItems = new ArrayList<>();

    /** The folder that holds the "saves" folder. */
    public DocumentFile savesParent() {
        return saveRootDir != null ? saveRootDir : gameDir;
    }

    public void reset() {
        interfaceConfig.reset();
        gameRunning = false;
        gameId = null;
        gameTitle = null;
        gameDir = null;
        saveRootDir = null;
        gameFile = null;
        mainDesc = "";
        varsDesc = "";
        actions = new ArrayList<>();
        objects = new ArrayList<>();
        menuItems = new ArrayList<>();
    }
}
