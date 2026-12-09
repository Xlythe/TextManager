package com.xlythe.sms;

import android.os.Bundle;

import androidx.annotation.Nullable;

import com.xlythe.messaging.theme.ThemedMessagingActivity;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.view.camera.viewer.MediaListener;
import com.xlythe.view.camera.viewer.MediaView;

/**
 * Shows a message's picture or video full screen. A picture zooms and pans; a video starts
 * playing, and a tap pauses and resumes it.
 */
public class MediaActivity extends ThemedMessagingActivity {
    public static final String EXTRA_ATTACHMENT = "attachment";

    // The picture or video, filling the screen.
    private MediaView mMedia;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_media);

        Attachment attachment = getIntent().getParcelableExtra(EXTRA_ATTACHMENT);
        mMedia = findViewById(R.id.media);
        mMedia.setMediaListener(new MediaListener() {
            @Override
            public void onMediaLoaded(@MediaView.MediaType int type) {
                // A video plays as soon as it opens, as tapping it in the conversation asked.
                if (type == MediaView.VIDEO && !isFinishing()) {
                    mMedia.play();
                }
            }
        });
        mMedia.setUri(attachment == null ? null : attachment.getUri());
    }

    @Override
    protected void onPause() {
        super.onPause();
        mMedia.pause();
    }
}
