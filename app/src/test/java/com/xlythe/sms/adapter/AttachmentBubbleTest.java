package com.xlythe.sms.adapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.core.content.ContextCompat;

import com.xlythe.sms.MediaActivity;
import com.xlythe.sms.R;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.VideoAttachment;
import com.xlythe.textmanager.text.VoiceAttachment;
import com.xlythe.view.camera.viewer.MediaView;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * A picture or video in a conversation shows in a MediaView cropped to the bubble's rounded
 * square. A tap opens it full screen, and a hold selects the message.
 */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 26)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AttachmentBubbleTest {
    // How long a wait for MediaView to work out a file lasts before it gives up.
    private static final long TIMEOUT_MILLIS = 5_000;

    // The application the files are written for.
    private final Application context = RuntimeEnvironment.getApplication();

    // What the bubble told its listener, in order.
    private final List<String> heard = new ArrayList<>();

    // Hosts the bubbles, themed as the app is.
    private ActivityController<MediaActivity> host;

    @After
    public void tearDown() {
        if (host != null) {
            host.pause().stop().destroy();
        }
    }

    @Test
    public void aPictureShowsInARoundedSquareThatOpensOnATapAndSelectsOnAHold() throws IOException {
        MessageAdapter.AttachmentViewHolder holder = bubble();
        holder.setMessage(host.get(), text(new ImageAttachment(png("photo.png"))), false);

        MediaView media = holder.itemView.findViewById(R.id.image);
        assertEquals(View.VISIBLE, media.getVisibility());
        assertEquals(ImageView.ScaleType.CENTER_CROP, media.getScaleType());
        assertFalse(media.isTapToPlayEnabled());
        assertFalse(media.isHoldToPlayEnabled());
        assertFalse(media.isProgressVisible());
        assertTrue(media.getClipToOutline());
        assertEquals(View.GONE, holder.itemView.findViewById(R.id.video_label).getVisibility());

        media.performClick();
        assertEquals(Collections.singletonList("open"), heard);
        media.performLongClick();
        assertEquals(Arrays.asList("open", "select"), heard);
    }

    @Test
    public void theGreySquareGoesOnceThePictureShows() throws IOException {
        MessageAdapter.AttachmentViewHolder holder = bubble();
        holder.setMessage(host.get(), text(new ImageAttachment(png("photo.png"))), false);

        MediaView media = holder.itemView.findViewById(R.id.image);
        assertEquals(loading(), colorOf(media.getBackground()));
        await(() -> media.getBackground() == null);
        assertNull(media.getBackground());
    }

    @Test
    public void aFileThatCannotShowKeepsItsGreySquare() throws IOException {
        MessageAdapter.AttachmentViewHolder holder = bubble();
        holder.setMessage(host.get(), text(new ImageAttachment(garbage("photo.jpg"))), false);

        MediaView media = holder.itemView.findViewById(R.id.image);
        // Long enough for MediaView to give up on the file.
        long until = System.currentTimeMillis() + 1_000;
        while (System.currentTimeMillis() < until) {
            idle();
        }
        assertEquals(loading(), colorOf(media.getBackground()));
    }

    @Test
    public void selectingTheMessageTintsItsPicture() throws IOException {
        MessageAdapter.AttachmentViewHolder holder = bubble();
        Text text = text(new ImageAttachment(png("photo.png")));

        // The tint is a colour filter on the view's layer, which darkens only what it draws.
        holder.setMessage(host.get(), text, true);
        MediaView media = holder.itemView.findViewById(R.id.image);
        assertEquals(View.LAYER_TYPE_HARDWARE, media.getLayerType());
        assertNull(media.getForeground());

        holder.setMessage(host.get(), text, false);
        assertEquals(View.LAYER_TYPE_NONE, media.getLayerType());
    }

    @Test
    public void aVideoKeepsItsPlayMark() throws IOException {
        MessageAdapter.AttachmentViewHolder holder = bubble();
        holder.setMessage(host.get(), text(new VideoAttachment(garbage("clip.mp4"))), false);

        assertEquals(View.VISIBLE, holder.itemView.findViewById(R.id.image).getVisibility());
        assertEquals(View.VISIBLE, holder.itemView.findViewById(R.id.video_label).getVisibility());
    }

    @Test
    public void aVoiceNoteUsesItsPlayerInstead() throws IOException {
        MessageAdapter.AttachmentViewHolder holder = bubble();
        holder.setMessage(host.get(), text(new VoiceAttachment(garbage("note.amr"))), false);

        assertEquals(View.GONE, holder.itemView.findViewById(R.id.image).getVisibility());
        assertEquals(View.VISIBLE, holder.itemView.findViewById(R.id.voice_playback).getVisibility());
    }

    /** A sent attachment bubble, as the conversation inflates it, that records what it hears. */
    private MessageAdapter.AttachmentViewHolder bubble() {
        host = Robolectric.buildActivity(MediaActivity.class, new Intent(context, MediaActivity.class))
                .setup();
        // On screen, as in the conversation: MediaView loads a file once it's attached.
        FrameLayout parent = new FrameLayout(host.get());
        host.get().setContentView(parent);
        View view = LayoutInflater.from(host.get())
                .inflate(R.layout.right_attachment_single, parent, false);
        parent.addView(view);
        return new MessageAdapter.AttachmentViewHolder(view, new MessageAdapter.OnClickListener() {
            @Override
            public void onItemClicked(Text text) {
                heard.add("item");
            }

            @Override
            public boolean onItemLongClicked(Text text, View... lifted) {
                heard.add("select");
                return true;
            }

            @Override
            public void onAttachmentClicked(Text text) {
                heard.add("open");
            }

            @Override
            public void onAttachmentClicked(Text text, Attachment attachment) {
                heard.add("open one");
            }

            @Override
            public void onShareClicked(Text text) {
                heard.add("share");
            }
        });
    }

    private static Text text(Attachment attachment) {
        return new Text.Builder().attach(attachment).build();
    }

    /** A real picture, which MediaView can show. */
    private Uri png(String name) throws IOException {
        File file = new File(context.getCacheDir(), name);
        Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLUE);
        try (OutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        return Uri.fromFile(file);
    }

    /** Four bytes under a media file's name, which nothing can show. */
    private Uri garbage(String name) throws IOException {
        File file = new File(context.getCacheDir(), name);
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(new byte[] {1, 2, 3, 4});
        }
        return Uri.fromFile(file);
    }

    private int loading() {
        return ContextCompat.getColor(context, R.color.loading);
    }

    private static int colorOf(Drawable drawable) {
        assertTrue(String.valueOf(drawable), drawable instanceof ColorDrawable);
        return ((ColorDrawable) drawable).getColor();
    }

    /** Runs the main looper until the condition holds, since MediaView works off the main thread. */
    private static void await(BooleanSupplier condition) {
        long until = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < until) {
            idle();
        }
    }

    private static void idle() {
        ShadowLooper.idleMainLooper();
        try {
            Thread.sleep(10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
