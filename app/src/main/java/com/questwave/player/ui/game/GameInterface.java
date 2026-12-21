package com.questwave.player.ui.game;

import com.questwave.player.model.libQP.RefreshInterfaceRequest;
import com.questwave.player.model.libQP.WindowType;

public interface GameInterface {

    void refresh(RefreshInterfaceRequest request);
    void showError(String message);

    /**
     * The game could not be opened on the current engine: show the error and offer to try
     * the game on the old QSP 5.7.0 engine.
     */
    void showErrorWithEngineOffer(String message);

    /**
     * A file the game needs could not be read because the player did not give "all files
     * access": show the error and a button that opens that setting.
     */
    void showErrorWithFilesAccessOffer(String message);

    /**
     * A game has started or failed to start; menus depending on it must be rebuilt.
     */
    void onGameStateChanged();

    /**
     * A save file was written; the list of the save slots must be read again.
     */
    void onSavesChanged();

    void showPicture(String path);
    void showMessage(String message);
    String showInputDialog(String prompt);
    String showExecutorDialog(String prompt);
    int showMenu();
    void showLoadGamePopup();
    void showSaveGamePopup();
    void showWindow(WindowType type, boolean show);

    /**
     * Set the counter location processing interval to <code>millis</code> milliseconds.
     */
    void setCounterInterval(int millis);

    /**
     * Execute <code>runnable</code> without processing the location counter.
     */
    void doWithCounterDisabled(Runnable runnable);
}
