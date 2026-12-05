package com.questwave.player.model.libQP;

import androidx.documentfile.provider.DocumentFile;

import java.util.ArrayList;

public class GameState {
    public final InterfaceConfiguration interfaceConfig = new InterfaceConfiguration();

    public volatile boolean gameRunning;
    public String gameId;
    public String gameTitle;
    public DocumentFile gameDir;
    // The folder the game was started from. OPENQST may move gameDir into a subfolder, but
    // the save slots stay in the "saves" folder of the original game folder.
    public DocumentFile saveRootDir;
    public DocumentFile gameFile;
    public String mainDesc = "";
    public String varsDesc = "";
    public ArrayList<QpListItem> actions = new ArrayList<>();
    public ArrayList<QpListItem> objects = new ArrayList<>();
    public ArrayList<QpMenuItem> menuItems = new ArrayList<>();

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
