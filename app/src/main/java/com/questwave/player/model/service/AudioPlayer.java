package com.questwave.player.model.service;

import static com.questwave.player.helpers.utils.StringUtil.isNotEmpty;
import static com.questwave.player.helpers.utils.ThreadUtil.throwIfNotMainThread;

import android.content.Context;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.anggrayudi.storage.file.DocumentFileCompat;
import com.anggrayudi.storage.file.DocumentFileType;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Plays game sounds. <code>sounds</code> is what the engine sees as "playing": it is
 * updated on the calling thread, so ISPLAY is correct right after PLAY or CLOSE.
 * The {@link MediaPlayer} instances are only touched on the audio thread.
 */
public class AudioPlayer {
    private final String TAG = this.getClass().getSimpleName();

    // While the sound is off or paused PLAY only registers the file, and all of them would
    // start at once when the sound is turned on. Keep only the most recent ones.
    private static final int MAX_WAITING_SOUNDS = 8;

    private final ConcurrentHashMap<String, Sound> sounds = new ConcurrentHashMap<>();
    private final AtomicLong playCounter = new AtomicLong();
    private HandlerThread audioThread;
    private volatile Handler audioHandler; // null while stopped
    private volatile boolean soundEnabled;
    private volatile boolean isPaused;
    private volatile Context context;
    private volatile Consumer<String> missingFileListener;

    public void start(@NonNull Context anyContext) {
        throwIfNotMainThread();
        context = anyContext.getApplicationContext();
        isPaused = false;
        if (audioThread != null) return;
        audioThread = new HandlerThread("audio");
        audioThread.start();
        audioHandler = new Handler(audioThread.getLooper());
    }

    public void stop() {
        throwIfNotMainThread();
        if (audioThread == null) return;
        closeAllFiles();
        // Runs the releases posted above before the thread exits.
        audioThread.quitSafely();
        audioThread = null;
        audioHandler = null;
        missingFileListener = null;
    }

    /** Called on the audio thread with the path of a sound that does not exist. */
    public void setMissingFileListener(@Nullable Consumer<String> listener) {
        missingFileListener = listener;
    }

    /** Removes the listener only if it is still the given one (a newer game may have set its own). */
    public void removeMissingFileListener(@Nullable Consumer<String> listener) {
        if (missingFileListener == listener) missingFileListener = null;
    }

    public void playFile(final String path, final int volume) {
        var handler = audioHandler;
        if (handler == null) {
            Log.w(TAG,"Audio service has not been started");
            return;
        }
        var sound = sounds.computeIfAbsent(path, Sound::new);
        sound.volume = volume;
        sound.order = playCounter.incrementAndGet();
        if (!soundEnabled || isPaused) dropOldWaitingSounds();
        handler.post(() -> {
            // Skip if it was closed in the meantime. Disabled or paused sounds stay
            // registered and are started by resume().
            if (sounds.get(path) == sound && soundEnabled && !isPaused) {
                doPlay(sound);
            }
        });
    }

    /** Forgets the oldest sounds that have not started, keeping the last few. */
    private void dropOldWaitingSounds() {
        while (true) {
            Sound oldest = null;
            int waiting = 0;
            for (var sound : sounds.values()) {
                if (sound.started) continue;
                waiting++;
                if (oldest == null || sound.order < oldest.order) oldest = sound;
            }
            if (waiting <= MAX_WAITING_SOUNDS || oldest == null) return;
            sounds.remove(oldest.path , oldest);
            com.questwave.player.helpers.diagnostics.QuestLog.event("Audio" ,
                    "Too many sounds waiting while the sound is off; dropped the oldest: "
                            + oldest.path);
        }
    }

    private void runOnAudioThread(final Runnable runnable) {
        var handler = audioHandler;
        if (handler != null) {
            handler.post(runnable);
        }
    }

    private void doPlay(final Sound sound) {
        sound.started = true;
        var volume = sound.volume / 100.f;
        try {
            if (sound.player != null) {
                sound.player.setVolume(volume, volume);
                if (!sound.player.isPlaying()) {
                    sound.player.start();
                }
                return;
            }
            var normPath = sound.path.replace("\\", "/");
            var file = DocumentFileCompat.doesExist(context, normPath)
                    ? DocumentFileCompat.fromFullPath(context, normPath, DocumentFileType.FILE, true)
                    : null;
            if (file == null) {
                Log.e(TAG,"Sound file not found: " + normPath);
                finish(sound);
                var listener = missingFileListener;
                if (listener != null) listener.accept(normPath);
                return;
            }
            var player = new MediaPlayer();
            sound.player = player; // from here finish() releases it
            player.setDataSource(context, file.getUri());
            player.prepare();
            player.setOnCompletionListener(mp -> finish(sound));
            player.setOnErrorListener((mp, what, extra) -> {
                Log.e(TAG,"Media player error " + what + "/" + extra);
                finish(sound);
                return true;
            });
            player.setVolume(volume, volume);
            player.start();
        } catch (IOException | IllegalStateException | IllegalArgumentException
                 | SecurityException ex) {
            Log.e(TAG,"Failed to play the sound", ex);
            finish(sound);
        }
    }

    private void finish(Sound sound) {
        sounds.remove(sound.path, sound);
        release(sound);
    }

    private void release(Sound sound) {
        if (sound.player != null) {
            sound.player.release();
            sound.player = null;
        }
    }

    public void closeAllFiles() {
        for (var path : sounds.keySet()) {
            closeFile(path);
        }
    }

    public void closeFile(final String path) {
        var sound = sounds.remove(path);
        if (sound != null) {
            runOnAudioThread(() -> release(sound));
        }
    }

    public void pause() {
        if (isPaused) return;
        isPaused = true;
        runOnAudioThread(() -> {
            for (var sound : sounds.values()) {
                if (sound.player != null && sound.player.isPlaying()) {
                    sound.player.pause();
                }
            }
        });
    }

    /** Ends a pause and starts whatever is waiting, if sound is enabled. */
    public void resume() {
        isPaused = false;
        runOnAudioThread(() -> {
            for (var sound : sounds.values()) {
                if (soundEnabled && !isPaused) {
                    doPlay(sound);
                }
            }
        });
    }

    public boolean isPlayingFile(String path) {
        return isNotEmpty(path) && sounds.containsKey(path);
    }

    public void setSoundEnabled(boolean enabled) {
        soundEnabled = enabled;
        if (!enabled) {
            runOnAudioThread(() -> {
                for (var sound : sounds.values()) {
                    if (sound.player != null && sound.player.isPlaying()) {
                        sound.player.pause();
                    }
                }
            });
        }
    }

    private static class Sound {
        private final String path;
        private volatile int volume;
        private volatile long order; // when PLAY was called last
        private volatile boolean started; // has been given to the media player
        private MediaPlayer player; // audio thread only

        private Sound(String path) {
            this.path = path;
        }
    }
}
