package com.xlythe.sms;

import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;

import com.xlythe.messaging.theme.MessagingTheme;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import com.xlythe.sms.util.SystemBars;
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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            // Let the viewer's surround reach the edges and keep playback inside the safe area.
            ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.media_viewport), (view, insets) -> {
                Insets bars = SystemBars.of(insets);
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }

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
    protected int navigationSurface(@Nullable MessagingTheme theme) {
        return Color.BLACK;
    }

    @Override
    protected void onPause() {
        super.onPause();
        mMedia.pause();
    }
}
