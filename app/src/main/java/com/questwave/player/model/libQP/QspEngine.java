package com.questwave.player.model.libQP;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * The QSP engines Questwave can run a game on. A game is played on one of them; the
 * choice is stored with the game (on the game page) and defaults to {@link #QSP_5_9_5}.
 */
public enum QspEngine {
    /** The current engine; plays every game that is written for QSP 5.x. */
    QSP_5_9_5("qsp-5.9.5", "5.9.5"),
    /** The old engine; for older games that do not run correctly on 5.9.5. */
    QSP_5_7_0("qsp-5.7.0", "5.7.0");

    public static final QspEngine DEFAULT = QSP_5_9_5;

    private final String id;
    private final String version;

    QspEngine(String id , String version) {
        this.id = id;
        this.version = version;
    }

    /** The value kept in the game's info file. */
    @NonNull
    public String id() {
        return id;
    }

    /** The version string the engine writes into its saves, e.g. "5.9.5". */
    @NonNull
    public String version() {
        return version;
    }

    /** The stored id back to an engine; an unknown or missing value gives the default. */
    @NonNull
    public static QspEngine fromId(@Nullable String id) {
        if (id != null) {
            var trimmed = id.trim();
            for (var engine : values()) {
                if (engine.id.equalsIgnoreCase(trimmed)) return engine;
            }
        }
        return DEFAULT;
    }

    /** The engine that writes the given version into its saves, or null if none does. */
    @Nullable
    public static QspEngine fromVersion(@Nullable String version) {
        if (version == null) return null;
        var trimmed = version.trim();
        for (var engine : values()) {
            if (engine.version.equals(trimmed)) return engine;
        }
        return null;
    }
}
