package com.questwave.player.model.libQP;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.documentfile.provider.DocumentFile;

import com.questwave.player.ui.game.GameInterface;

public interface LibQpProxy {
    /**
     * Starts the library thread and initialises the given engine. Main thread only.
     */
    void start(QspEngine engine);

    /**
     * @return the engine of the current session (the one given to {@link #start}), or the
     * default engine when no game is running.
     */
    QspEngine getEngine();

    /**
     * Stops the library thread.
     */
    void stop();

    /**
     * @return <code>true</code> between {@link #start(QspEngine)} and {@link #stop()}.
     * Main thread only. It is <code>false</code> again after the process is recreated.
     */
    boolean isStarted();

    void enableDebugMode (boolean isDebug);

    String getVersionQSP();
    String getCompiledDateTime();

    void runGame(String id, String title, DocumentFile dir, DocumentFile file);
    void restartGame();
    void loadGameState(Uri uri);
    void saveGameState(Uri uri);

    /** The same, and runs the action once the save is in the file; a failed save does not. */
    void saveGameState(Uri uri, @Nullable Runnable onSaved);

    /**
     * @param shown the list of actions the tapped row belongs to; the tap is ignored if the
     *              game has a different list by now
     */
    void onActionClicked(int index, java.util.List<QpListItem> shown);
    void onObjectSelected(int index);
    void onInputAreaClicked();
    void onUseExecutorString();

    /**
     * Starts execution of the specified line of code in the library.
     */
    void execute(String code);

    /**
     * Starts processing the location counter in the library.
     */
    void executeCounter();

    GameState getGameState();

    void setGameInterface(GameInterface view);

    /**
     * Removes the interface only if it is still <code>view</code>. A closed game screen
     * can be destroyed after the next one has already attached itself.
     */
    void detachGameInterface(GameInterface view);
}
