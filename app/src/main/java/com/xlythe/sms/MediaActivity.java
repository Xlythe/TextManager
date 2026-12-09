package com.xlythe.sms;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.util.Log;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.VideoView;

import com.davemorrissey.labs.subscaleview.ImageSource;
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.VideoAttachment;
import com.xlythe.view.camera.MediaTags;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.Formatter;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import com.xlythe.messaging.theme.ThemedMessagingActivity;

public class MediaActivity extends ThemedMessagingActivity {
    private static final String TAG = MediaActivity.class.getSimpleName();

    public static final String EXTRA_ATTACHMENT = "attachment";
    private static final int PROGRESS = 0;

    /** Reads a picture's orientation off the main thread. */
    private static final Executor ORIENTATION_EXECUTOR = Executors.newSingleThreadExecutor();

    private Attachment mAttachment;
    private final Handler mHandler = new MessageHandler(this);
    private ProgressBar mProgress;
    private VideoView mPlayer;
    private ImageButton mPauseButton;
    private TextView mCurrentTime;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_media);

        mAttachment = getIntent().getParcelableExtra(EXTRA_ATTACHMENT);

        final SubsamplingScaleImageView image = findViewById(R.id.image);
        mPlayer = findViewById(R.id.video);
        mPauseButton = findViewById(R.id.play);
        mCurrentTime = findViewById(R.id.duration);
        mProgress = findViewById(R.id.seek);
        mProgress.setMax(1000);

        mPauseButton.setOnClickListener(mPauseListener);

        Uri uri = mAttachment.getUri();

        if (mAttachment instanceof VideoAttachment) {
            image.setVisibility(View.GONE);
            mPlayer.setVisibility(View.VISIBLE);
            mPlayer.setVideoURI(uri);

            mPlayer.setOnPreparedListener(mp -> {
                mPlayer.start();
                show();
            });
        } else {
            mPlayer.setVisibility(View.GONE);
            mPauseButton.setVisibility(View.GONE);
            mCurrentTime.setVisibility(View.GONE);
            mProgress.setVisibility(View.GONE);
            image.setVisibility(View.VISIBLE);

            // Due to a bug in SubsamplingScaleImageView, it does not always read Exif rotation
            // appropriately. We'll read it ourselves, off the main thread, before showing it.
            Uri imageUri = mAttachment.getUri();
            File imageFile = imageUri.getScheme() == null ? new File(imageUri.getPath()) : null;
            Context context = getApplicationContext();
            ORIENTATION_EXECUTOR.execute(() -> {
                int orientation = readOrientation(context, imageUri, imageFile);
                runOnUiThread(() -> {
                    if (isDestroyed()) {
                        return;
                    }
                    image.setOrientation(orientation);
                    image.setImage(ImageSource.uri(imageUri));
                });
            });
        }
    }

    /** The SubsamplingScaleImageView orientation that stands a picture upright. */
    @WorkerThread
    private static int readOrientation(@NonNull Context context, @NonNull Uri uri,
            @Nullable File file) {
        try {
            MediaTags tags = file != null ? MediaTags.open(file) : MediaTags.open(context, uri);
            switch (tags.getRotation()) {
                case 90:
                    return SubsamplingScaleImageView.ORIENTATION_90;
                case 180:
                    return SubsamplingScaleImageView.ORIENTATION_180;
                case 270:
                    return SubsamplingScaleImageView.ORIENTATION_270;
                default:
                    return SubsamplingScaleImageView.ORIENTATION_0;
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to read the attachment's orientation", e);
            return SubsamplingScaleImageView.ORIENTATION_USE_EXIF;
        }
    }

    public void show() {
        updatePausePlay();
        mHandler.sendEmptyMessage(PROGRESS);
    }

    private final View.OnClickListener mPauseListener = v -> {
        doPauseResume();
        show();
    };

    private String stringForTime(int timeMs) {
        int totalSeconds = timeMs / 1000;

        int seconds = totalSeconds % 60;
        int minutes = (totalSeconds / 60) % 60;
        int hours   = totalSeconds / 3600;

        Formatter formatter = new Formatter(Locale.getDefault());

        if (hours > 0) {
            return formatter.format("%d:%02d:%02d", hours, minutes, seconds).toString();
        } else {
            return formatter.format("%02d:%02d", minutes, seconds).toString();
        }
    }

    private int setProgress() {
        if (mPlayer == null) {
            return 0;
        }

        int position = mPlayer.getCurrentPosition();
        int duration = mPlayer.getDuration();
        if (mProgress != null) {
            if (duration > 0) {
                // add 200ms because it always stops a bit short
                long pos = 1000L * (position + 200) / duration;
                mProgress.setProgress( (int) pos);
            }
            int percent = mPlayer.getBufferPercentage();
            mProgress.setSecondaryProgress(percent * 10);
        }

        if (mCurrentTime != null)
            mCurrentTime.setText(stringForTime(position));

        return position;
    }

    public void updatePausePlay() {
        if (mPlayer.isPlaying()) {
            mPauseButton.setImageResource(R.drawable.ic_pause);
        } else {
            mPauseButton.setImageResource(R.drawable.ic_play);
        }
    }

    private void doPauseResume() {
        if (mPlayer.isPlaying()) {
            mPlayer.pause();
        } else {
            mPlayer.start();
        }
        updatePausePlay();
    }

    private static class MessageHandler extends Handler {
        private final WeakReference<MediaActivity> mView;

        MessageHandler(MediaActivity view) {
            mView = new WeakReference<>(view);
        }

        @Override
        public void handleMessage(Message msg) {
            MediaActivity view = mView.get();
            if (view == null || view.mPlayer == null) {
                return;
            }

            view.setProgress();
            if (view.mPlayer.isPlaying()) {
                msg = obtainMessage(PROGRESS);
                sendMessage(msg);
            }
            view.updatePausePlay();
        }
    }
}
