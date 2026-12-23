package com.questwave.player.ui.dialogs;

import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.Movie;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.databinding.ObservableField;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;

import com.questwave.player.R;
import com.questwave.player.helpers.utils.MediaSource;
import com.questwave.player.databinding.DialogImageBinding;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class GameDialogFrags extends GamePatternDialogFrags {
    private static final String TAG = "GameDialogFrags";
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private ArrayList<String> items;
    private GameDialogType dialogType;
    private DialogImageBinding imageBinding;
    private VideoView videoView;
    private AnimatedGifView gifView;
    private FrameLayout mediaContainer;
    private ExecutorService gifDecoder;
    private Future<?> gifDecodeTask;
    private int savedVideoPosition;
    private boolean videoFailed;
    private String processedMsg;
    private String message;
    private boolean offerOldEngine;
    private boolean offerFilesAccess;
    private String template;

    public ObservableField<String> pathToImage = new ObservableField<>();

    /** Adds the "Try on QSP 5.7.0" button to an error dialog. */
    public void setOfferOldEngine(boolean offerOldEngine) {
        this.offerOldEngine = offerOldEngine;
    }

    /** Adds the "Open settings" button (all files access) to an error dialog. */
    public void setOfferFilesAccess(boolean offerFilesAccess) {
        this.offerFilesAccess = offerFilesAccess;
    }

    private void openFilesAccessSettings() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return;
        var context = requireContext();
        try {
            startActivity(new android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION ,
                    Uri.parse("package:" + context.getPackageName())));
        } catch (RuntimeException ex) {
            startActivity(new android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    public void setDialogType(GameDialogType dialogType) {
        this.dialogType = dialogType;
    }

    public void setItems(ArrayList<String> items) {
        this.items = items;
    }

    public void setProcessedMsg(String processedMsg) {
        this.processedMsg = processedMsg;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public void applyTemplate(@NonNull String text) {
        template = text;
        var dialog = getDialog();
        if (dialog instanceof AlertDialog alertDialog) {
            var textInputLayout =
                    (TextInputLayout) alertDialog.findViewById(R.id.inputBox_edit);
            if (textInputLayout != null && textInputLayout.getEditText() != null) {
                textInputLayout.getEditText().setText(text);
            }
        }
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        var builder = new MaterialAlertDialogBuilder(requireContext());
        if (savedInstanceState != null) {
            if (savedInstanceState.containsKey("selectedDialogType")) {
                dialogType = GameDialogType.valueOf(savedInstanceState.getString("selectedDialogType"));
            }
            if (savedInstanceState.containsKey("items")) {
                items = savedInstanceState.getStringArrayList("items");
            }
            if (savedInstanceState.containsKey("message")) {
                message = savedInstanceState.getString("message");
            }
            offerOldEngine = savedInstanceState.getBoolean("offerOldEngine" , false);
            offerFilesAccess = savedInstanceState.getBoolean("offerFilesAccess" , false);
            if (savedInstanceState.containsKey("pathToImage")) {
                pathToImage.set(savedInstanceState.getString("pathToImage"));
            }
            if (savedInstanceState.containsKey("processedMsg")) {
                processedMsg = savedInstanceState.getString("processedMsg");
            }
            if (savedInstanceState.containsKey("template")) {
                template = savedInstanceState.getString("template");
            }
            savedVideoPosition = savedInstanceState.getInt("videoPosition", 0);
        }
        switch (dialogType) {
            case EXECUTOR_DIALOG , INPUT_DIALOG -> {
                final var executorView =
                        getLayoutInflater().inflate(R.layout.dialog_input , null);
                var textInputLayout =
                        (TextInputLayout) executorView.findViewById(R.id.inputBox_edit);
                textInputLayout.setHint(message);
                builder.setView(executorView);
                builder.setPositiveButton(android.R.string.ok ,
                        (dialog , which) -> listener.onDialogPositiveClick(this));
                builder.setNegativeButton(requireContext().getString(R.string.selectTemplateFile) ,
                        (dialog , which) -> {});
                return builder.create();
            }
            case ERROR_DIALOG -> {
                builder.setTitle(R.string.error);
                builder.setMessage(offerOldEngine
                        ? message + "\n\n" + requireContext().getString(R.string.engineOfferHint)
                        : offerFilesAccess
                        ? message + "\n\n" + requireContext().getString(R.string.filesAccessHint)
                        : message);
                builder.setPositiveButton(android.R.string.ok ,
                        (dialog , which) -> {});
                if (offerOldEngine) {
                    builder.setNegativeButton(R.string.tryOldEngine ,
                            (dialog , which) -> listener.onDialogNegativeClick(this));
                } else if (offerFilesAccess) {
                    builder.setNegativeButton(R.string.openFilesAccess ,
                            (dialog , which) -> openFilesAccessSettings());
                }
                // The error text is needed for bug reports: it can be copied with the button
                // and selected by a long press.
                builder.setNeutralButton(R.string.crashReportCopy , null);
                var errorDialog = builder.create();
                errorDialog.setOnShowListener(shown -> {
                    var messageView = errorDialog.findViewById(android.R.id.message);
                    if (messageView instanceof android.widget.TextView text) {
                        text.setTextIsSelectable(true);
                    }
                    // Set here, not in the builder: the dialog must stay open after a copy.
                    errorDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(
                            v -> copyErrorText());
                });
                return errorDialog;
            }
            case CLOSE_DIALOG -> {
                builder.setMessage(requireContext().getString(R.string.promptCloseGame));
                builder.setPositiveButton(android.R.string.ok ,
                        (dialog , which) -> listener.onDialogPositiveClick(this));
                builder.setNegativeButton(android.R.string.cancel ,
                        (dialog , which) -> {});
                return builder.create();
            }
            case IMAGE_DIALOG -> {
                String mediaPath = pathToImage.get();
                String extension = getExtension(mediaPath);

                if ("gif".equals(extension)) {
                    mediaContainer = createMediaContainer(createStatusView(R.string.mediaLoading));
                    builder.setView(mediaContainer);
                    decodeGifAsync(mediaPath, mediaContainer);
                } else if (isVideoExtension(extension)) {
                    videoView = createVideoView(mediaPath);
                    mediaContainer = createMediaContainer(videoView);
                    videoView.setOnErrorListener((player, what, extra) -> {
                        videoFailed = true;
                        Log.e(TAG, "Video playback failed (what=" + what + ", extra=" + extra + ")");
                        showMediaError();
                        return true;
                    });
                    builder.setView(mediaContainer);
                } else {
                    // Keep the existing Picasso path unchanged for still images.
                    imageBinding = DialogImageBinding.inflate(getLayoutInflater());
                    imageBinding.setDialogFragment(this);
                    imageBinding.imageBox.setOnClickListener(v -> dismiss());
                    builder.setView(imageBinding.getRoot());
                }
                var mediaDialog = builder.create();
                makeFrameless(mediaDialog);
                return mediaDialog;
            }
            case LOAD_DIALOG -> {
                builder.setMessage(requireContext().getString(R.string.loadGamePopup));
                builder.setPositiveButton(android.R.string.ok ,
                        (dialog , which) -> listener.onDialogPositiveClick(this));
                builder.setNegativeButton(android.R.string.no ,
                        (dialog , which) -> {});
                return builder.create();
            }
            case MENU_DIALOG -> {
                builder.setItems(items.toArray(new CharSequence[0]) ,
                        (dialog , which) -> listener.onDialogListClick(this , which));
                return builder.create();
            }
            case MESSAGE_DIALOG -> {
                builder.setMessage(processedMsg);
                builder.setPositiveButton(android.R.string.ok ,
                        (dialog , which) -> listener.onDialogPositiveClick(this));
                return builder.create();
            }
        }
        return super.onCreateDialog(savedInstanceState);
    }

    @Nullable
    private String getExtension(@Nullable String path) {
        if (path == null) return "";
        int dot = path.lastIndexOf('.');
        if (dot < 0 || dot == path.length() - 1) return "";
        return path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private boolean isVideoExtension(String extension) {
        return "webm".equals(extension) || "mp4".equals(extension)
                || "3gp".equals(extension);
    }

    private FrameLayout createMediaContainer(View mediaView) {
        var metrics = getResources().getDisplayMetrics();
        int width = (int) (metrics.widthPixels * 0.90f);
        int height = (int) (metrics.heightPixels * 0.72f);
        var container = new FrameLayout(requireContext());
        container.setLayoutParams(new ViewGroup.LayoutParams(width, height));
        // A tap closes the picture, like it does for a still image.
        container.setOnClickListener(v -> {
            com.questwave.player.helpers.diagnostics.QuestLog.event("Media" , "Dialog closed by a tap");
            dismiss();
        });
        container.addView(mediaView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return container;
    }

    private void decodeGifAsync(@Nullable String path, @NonNull FrameLayout target) {
        if (path == null) {
            showMediaError();
            return;
        }

        final var appContext = requireContext().getApplicationContext();
        gifDecoder = Executors.newSingleThreadExecutor(runnable -> {
            var thread = new Thread(runnable, "Questwave-GifDecoder");
            thread.setDaemon(true);
            return thread;
        });
        gifDecodeTask = gifDecoder.submit(() -> {
            Movie decodedMovie = null;
            try (var input = MediaSource.open(appContext , path)) {
                decodedMovie = Movie.decodeStream(input);
            } catch (IOException | RuntimeException error) {
                Log.e(TAG, "Could not decode GIF", error);
            }

            if (Thread.currentThread().isInterrupted()) return;
            final Movie movie = decodedMovie;
            MAIN_HANDLER.post(() -> {
                // A dismissed or recreated dialog must not receive an old decode result.
                if (!isAdded() || mediaContainer != target) return;
                target.removeAllViews();
                if (movie == null) {
                    target.addView(createStatusView(R.string.mediaPlaybackFailed),
                            new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                    return;
                }

                Log.d(TAG, "GIF decoded successfully: " + movie.width() + "x" + movie.height());
                gifView = new AnimatedGifView(target.getContext(), movie);
                target.addView(gifView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                if (getLifecycle().getCurrentState().isAtLeast(
                        androidx.lifecycle.Lifecycle.State.STARTED)) {
                    gifView.startAnimation();
                }
            });
        });
    }

    private TextView createStatusView(int messageResource) {
        var status = new TextView(requireContext());
        status.setText(messageResource);
        status.setGravity(android.view.Gravity.CENTER);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        status.setPadding(padding, padding, padding, padding);
        return status;
    }

    private void showMediaError() {
        if (mediaContainer == null) return;
        mediaContainer.removeAllViews();
        mediaContainer.addView(createStatusView(R.string.mediaPlaybackFailed),
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /**
     * Shows only the picture: no rounded dialog background and no shadow. A video is drawn on
     * its own surface, which ignores the rounded corners of the dialog, so its square frame
     * stuck out over the rounded background.
     */
    private static void makeFrameless(@NonNull Dialog dialog) {
        var window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
        }
    }

    private void copyErrorText() {
        var context = requireContext();
        var clipboard = (android.content.ClipboardManager)
                context.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        if (clipboard == null || message == null) return;
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                context.getString(R.string.error), message));
        // Android 13+ shows its own "copied" confirmation.
        if (android.os.Build.VERSION.SDK_INT < 33) {
            android.widget.Toast.makeText(context , R.string.errorCopied ,
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private VideoView createVideoView(String path) {
        var view = new VideoView(requireContext());
        // No MediaController: its bar popped up over the video on every touch. The video
        // plays in a loop, like a gif; a tap closes the dialog (see createMediaContainer).
        // The sound setting of the game applies to the video as well.
        final var soundOn = androidx.preference.PreferenceManager
                .getDefaultSharedPreferences(requireContext()).getBoolean("sound" , false);
        view.setOnPreparedListener(player -> {
            player.setLooping(true);
            if (!soundOn) player.setVolume(0f , 0f);
            Log.d(TAG, "Video prepared: " + player.getVideoWidth() + "x"
                    + player.getVideoHeight() + ", duration=" + player.getDuration());
            if (savedVideoPosition > 0) {
                view.seekTo(savedVideoPosition);
                savedVideoPosition = 0;
            }
        });
        view.setVideoURI(MediaSource.toUri(requireContext() , path));
        return view;
    }

    /**
     * The fragment owns the cancel listener of its dialog and replaces one set on the builder,
     * so a menu closed with Back or a tap outside is reported from here.
     */
    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        if (dialogType == GameDialogType.MENU_DIALOG) listener.onDialogNegativeClick(this);
    }

    @Override
    public void onStart() {
        super.onStart();
        if (videoView != null && !videoFailed) {
            videoView.start();
        }
        if (gifView != null) {
            gifView.startAnimation();
        }
    }

    @Override
    public void onStop() {
        if (videoView != null) {
            int position = videoView.getCurrentPosition();
            if (position > 0) savedVideoPosition = position;
            videoView.pause();
        }
        if (gifView != null) {
            gifView.stopAnimation();
        }
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();
        final var dialog = (AlertDialog) getDialog();
        if (dialogType.equals(GameDialogType.EXECUTOR_DIALOG) ||
                dialogType.equals(GameDialogType.INPUT_DIALOG)) {
            if (dialog != null) {
                var textInputLayout = (TextInputLayout) dialog.findViewById(R.id.inputBox_edit);
                if (textInputLayout != null && textInputLayout.getEditText() != null) {
                    // onResume comes again after the app was minimized: do not overwrite
                    // what has been typed (the field restores its own text).
                    var edit = textInputLayout.getEditText();
                    if (edit.getText() == null || edit.getText().length() == 0) {
                        edit.setText(template);
                    }
                }
                var negativeButton = (Button) dialog.getButton(Dialog.BUTTON_NEGATIVE);
                negativeButton.setOnClickListener(v -> listener.onDialogNegativeClick(this));
            }
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("selectedDialogType", dialogType.toString());
        if (videoView != null) {
            int position = videoView.getCurrentPosition();
            if (position > 0) savedVideoPosition = position;
        }
        outState.putInt("videoPosition", savedVideoPosition);
        if (items != null) {
            outState.putStringArrayList("items", items);
        }
        if (message != null) {
            outState.putString("message" , message);
        }
        outState.putBoolean("offerOldEngine" , offerOldEngine);
        outState.putBoolean("offerFilesAccess" , offerFilesAccess);
        if (pathToImage != null) {
            outState.putString("pathToImage" , pathToImage.get());
        }
        if (processedMsg != null) {
            outState.putString("processedMsg", processedMsg);
        }
        if (template != null) {
            outState.putString("template", template);
        }
    }

    @Override
    public void onDestroyView() {
        if (gifDecodeTask != null) {
            gifDecodeTask.cancel(true);
            gifDecodeTask = null;
        }
        if (gifDecoder != null) {
            gifDecoder.shutdownNow();
            gifDecoder = null;
        }
        if (videoView != null) {
            videoView.stopPlayback();
            videoView = null;
        }
        if (gifView != null) {
            gifView.stopAnimation();
            gifView = null;
        }
        mediaContainer = null;
        super.onDestroyView();
        if (imageBinding != null)
            imageBinding = null;
    }

    private static class AnimatedGifView extends View {
        private final Movie movie;
        private long animationStartedAt;
        private boolean animating;

        AnimatedGifView(android.content.Context context, Movie movie) {
            super(context);
            this.movie = movie;
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }

        void startAnimation() {
            if (movie != null && !animating) {
                animationStartedAt = SystemClock.uptimeMillis();
                animating = true;
                invalidate();
            }
        }

        void stopAnimation() {
            animating = false;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int duration = movie.duration();
            if (duration <= 0) duration = 1000;
            int frameTime = (int) ((SystemClock.uptimeMillis() - animationStartedAt) % duration);
            movie.setTime(frameTime);

            float scale = Math.min(
                    (float) getWidth() / Math.max(1, movie.width()),
                    (float) getHeight() / Math.max(1, movie.height()));
            float left = (getWidth() - movie.width() * scale) / 2f;
            float top = (getHeight() - movie.height() * scale) / 2f;

            int saveCount = canvas.save();
            canvas.translate(left, top);
            canvas.scale(scale, scale);
            movie.draw(canvas, 0, 0);
            canvas.restoreToCount(saveCount);

            if (animating) {
                postInvalidateOnAnimation();
            }
        }
    }
}
