package com.xlythe.sms.fragment;

import android.Manifest;
import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresPermission;

import com.xlythe.view.camera.CameraView;
import com.xlythe.view.camera.CaptureResult;

import java.io.File;
import java.util.UUID;

/**
 * The chat camera. Every picture and video it takes, from the shutter or a shutter key, is written
 * to a private cache file and reported to {@link #setOnCaptureResultListener}, so a draft never
 * reaches the gallery.
 */
public final class ConversationCameraView extends CameraView {
    /** Hears each capture once it is written or has failed, or null to drop them. */
    @Nullable private OnCaptureResultListener mCaptureResultListener;

    public ConversationCameraView(Context context, AttributeSet attrs) {
        super(context, attrs);
        // A held shutter key records into the gallery, so a held key takes a picture instead.
        setKeyHoldAction(KeyHoldAction.NONE);
    }

    /** Sets who hears each capture: its private file, or why it failed. */
    @MainThread
    public void setOnCaptureResultListener(@Nullable OnCaptureResultListener listener) {
        mCaptureResultListener = listener;
    }

    @Override
    public void takePicture() {
        takePicture(newCaptureFile(".jpg"), this::onCaptureResult);
    }

    @Override
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    public void startRecording() {
        startRecording(newCaptureFile(".mp4"), this::onCaptureResult);
    }

    private void onCaptureResult(@NonNull CaptureResult result) {
        OnCaptureResultListener listener = mCaptureResultListener;
        if (listener != null) {
            listener.onCaptureResult(result);
        }
    }

    @NonNull
    private File newCaptureFile(@NonNull String extension) {
        return new File(getContext().getCacheDir(), "capture-" + UUID.randomUUID() + extension);
    }
}
