package com.questwave.player.ui.dialogs;

import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.Movie;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.databinding.ObservableField;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;

import com.questwave.player.R;
import com.questwave.player.databinding.DialogImageBinding;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;

public class GameDialogFrags extends GamePatternDialogFrags {
    private ArrayList<String> items;
    private GameDialogType dialogType;
    private DialogImageBinding imageBinding;
    private VideoView videoView;
    private AnimatedGifView gifView;
    private String processedMsg;
    private String message;
    private String template;

    public ObservableField<String> pathToImage = new ObservableField<>();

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
            if (savedInstanceState.containsKey("pathToImage")) {
                pathToImage.set(savedInstanceState.getString("pathToImage"));
            }
            if (savedInstanceState.containsKey("processedMsg")) {
                processedMsg = savedInstanceState.getString("processedMsg");
            }
        }
        switch (dialogType) {
            case EXECUTOR_DIALOG , INPUT_DIALOG -> {
                final var executorView =
                        getLayoutInflater().inflate(R.layout.dialog_input , null);
                var textInputLayout =
                        (TextInputLayout) executorView.findViewById(R.id.inputBox_edit);
                textInputLayout.setHelperText(message);
                builder.setView(executorView);
                builder.setPositiveButton(android.R.string.ok ,
                        (dialog , which) -> listener.onDialogPositiveClick(this));
                builder.setNegativeButton(requireContext().getString(R.string.selectTemplateFile) ,
                        (dialog , which) -> {});
                return builder.create();
            }
            case ERROR_DIALOG -> {
                builder.setTitle(R.string.error);
                builder.setMessage(message);
                builder.setPositiveButton(android.R.string.ok ,
                        (dialog , which) -> {});
                return builder.create();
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
                    gifView = createGifView(mediaPath);
                    builder.setView(createMediaContainer(gifView));
                } else if (isVideoExtension(extension)) {
                    videoView = createVideoView(mediaPath);
                    builder.setView(createMediaContainer(videoView));
                } else {
                    // Keep the existing Picasso path unchanged for still images.
                    imageBinding = DialogImageBinding.inflate(getLayoutInflater());
                    imageBinding.setDialogFragment(this);
                    imageBinding.imageBox.setOnClickListener(v -> dismiss());
                    builder.setView(imageBinding.getRoot());
                }
                return builder.create();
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
                builder.setOnCancelListener(dialog -> listener.onDialogNegativeClick(this));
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
        container.addView(mediaView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return container;
    }

    private AnimatedGifView createGifView(String path) {
        try (var input = new FileInputStream(new File(path))) {
            Movie movie = Movie.decodeStream(input);
            if (movie != null) {
                return new AnimatedGifView(requireContext(), movie);
            }
        } catch (IOException | RuntimeException ignored) {
            // The fallback below keeps a missing or unsupported GIF from crashing the dialog.
        }
        var error = new TextView(requireContext());
        error.setText(R.string.image);
        error.setGravity(android.view.Gravity.CENTER);
        return new AnimatedGifView(requireContext(), null, error);
    }

    private VideoView createVideoView(String path) {
        var view = new VideoView(requireContext());
        var controller = new MediaController(requireContext());
        controller.setAnchorView(view);
        view.setMediaController(controller);
        view.setVideoURI(Uri.fromFile(new File(path)));
        view.setOnErrorListener((player, what, extra) -> {
            view.setVisibility(View.INVISIBLE);
            return true;
        });
        return view;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (videoView != null) {
            videoView.start();
        }
        if (gifView != null) {
            gifView.startAnimation();
        }
    }

    @Override
    public void onStop() {
        if (videoView != null) {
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
        if (getArguments() != null) {
            template = getArguments().getString("template");
        }
        final var dialog = (AlertDialog) getDialog();
        if (dialogType.equals(GameDialogType.EXECUTOR_DIALOG) ||
                dialogType.equals(GameDialogType.INPUT_DIALOG)) {
            if (dialog != null) {
                var textInputLayout = (TextInputLayout) dialog.findViewById(R.id.inputBox_edit);
                if (textInputLayout != null && textInputLayout.getEditText() != null) {
                    textInputLayout.getEditText().setText(template);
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
        if (items != null) {
            outState.putStringArrayList("items", items);
        }
        if (message != null) {
            outState.putString("message" , message);
        }
        if (pathToImage != null) {
            outState.putString("pathToImage" , pathToImage.get());
        }
        if (processedMsg != null) {
            outState.putString("processedMsg", processedMsg);
        }
    }

    @Override
    public void onDestroyView() {
        if (videoView != null) {
            videoView.stopPlayback();
            videoView = null;
        }
        if (gifView != null) {
            gifView.stopAnimation();
            gifView = null;
        }
        super.onDestroyView();
        if (imageBinding != null)
            imageBinding = null;
    }

    private static class AnimatedGifView extends View {
        private final Movie movie;
        private final TextView errorView;
        private long animationStartedAt;
        private boolean animating;

        AnimatedGifView(android.content.Context context, Movie movie) {
            this(context, movie, null);
        }

        AnimatedGifView(android.content.Context context, Movie movie, TextView errorView) {
            super(context);
            this.movie = movie;
            this.errorView = errorView;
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
            if (movie == null) {
                if (errorView != null) {
                    errorView.layout(0, 0, getWidth(), getHeight());
                    errorView.draw(canvas);
                }
                return;
            }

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
