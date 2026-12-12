package com.xlythe.sms;

import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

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
        AttachmentSaver saver = new AttachmentSaver(this);
        Attachment attachment = getIntent().getParcelableExtra(EXTRA_ATTACHMENT);
        View save = findViewById(R.id.save_media);
        save.setVisibility(AttachmentSaver.canSave(attachment) ? View.VISIBLE : View.GONE);
        save.setOnClickListener(view -> saver.chooseDestination(attachment));

        ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) save.getLayoutParams();
        int initialTop = margins.topMargin;
        int initialLeft = margins.leftMargin;
        int initialRight = margins.rightMargin;
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.media_viewport), (view, insets) -> {
            Insets bars = SystemBars.of(insets);
            boolean padViewport = Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM;
            if (padViewport) {
                // Let the viewer's surround reach the edges and keep playback inside the safe area.
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            }
            int top = initialTop + (padViewport ? 0 : bars.top);
            int left = initialLeft + (padViewport ? 0 : bars.left);
            int right = initialRight + (padViewport ? 0 : bars.right);
            if (top != margins.topMargin || left != margins.leftMargin || right != margins.rightMargin) {
                margins.setMargins(left, top, right, margins.bottomMargin);
                save.setLayoutParams(margins);
            }
            return insets;
        });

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
