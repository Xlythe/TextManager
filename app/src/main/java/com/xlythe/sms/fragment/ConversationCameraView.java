package com.xlythe.sms.fragment;

import android.Manifest;
import android.content.Context;
import android.util.AttributeSet;
import androidx.annotation.RequiresPermission;
import com.xlythe.view.camera.CameraView;
import java.io.File;
import java.util.UUID;

/** The chat camera keeps drafts private and delivers them through the file capture callbacks. */
public final class ConversationCameraView extends CameraView {
    public ConversationCameraView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override public void takePicture() {
        takePicture(new File(getContext().getCacheDir(), "capture-" + UUID.randomUUID() + ".jpg"));
    }

    @Override @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    public void startRecording() {
        startRecording(new File(getContext().getCacheDir(), "capture-" + UUID.randomUUID() + ".mp4"));
    }
}
