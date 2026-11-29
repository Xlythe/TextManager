package com.xlythe.textmanager.text;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.*;

import android.Manifest;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Bundle;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.GrantPermissionRule;
import com.xlythe.textmanager.text.pdu.PduPart;
import com.xlythe.textmanager.text.pdu.SendReq;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.Random;

/** Exercises the Android bitmap, video decoder, encoder and muxer used by an actual Fetch worker. */
@RunWith(AndroidJUnit4.class)
public class CarrierMediaTest {
    @Rule public final GrantPermissionRule permissions = GrantPermissionRule.grant(
            Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS, Manifest.permission.READ_PHONE_STATE);
    private final Context context = getInstrumentation().getTargetContext();

    @Test public void mixedAttachmentsFitOneBudgetAndRetainTheirOrderAndAudio() throws Exception {
        File photo = File.createTempFile("photo", ".jpg", context.getCacheDir());
        File video = File.createTempFile("picked", ".webm", context.getCacheDir());
        File encoded = File.createTempFile("received", ".mp4", context.getCacheDir());
        try {
            Bitmap bitmap = Bitmap.createBitmap(1500, 1100, Bitmap.Config.ARGB_8888);
            int[] pixels = new int[1500 * 1100];
            Random noise = new Random(42);
            for (int i = 0; i < pixels.length; i++) pixels[i] = noise.nextInt() | 0xff000000;
            bitmap.setPixels(pixels, 0, 1500, 0, 0, 1500, 1100);
            try (FileOutputStream out = new FileOutputStream(photo)) { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)); }
            bitmap.recycle();
            try (InputStream in = getInstrumentation().getContext().getAssets().open("mms/imported-video.webm")) {
                Files.copy(in, video.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            Bundle config = new Bundle();
            config.putInt("maxMessageSize", 85_000);
            config.putInt("maxImageWidth", 420);
            config.putInt("maxImageHeight", 280);
            MmsMedia limits = new MmsMedia(config);
            Text text = new Text.Builder().addRecipient(new Contact("+12025550147"))
                    .attach(new ImageAttachment(Uri.fromFile(photo))).addAttachment(new VideoAttachment(Uri.fromFile(video)))
                    .message("Photo and video").build();
            SendReq request = text.getSendRequest(context, "Mixed media", false, false, limits);
            assertTrue(text.getByteData().length <= limits.maxBytes);
            assertEquals(4, request.getBody().getPartsNum());
            PduPart first = request.getBody().getPart(1);
            assertEquals("image/jpeg", new String(first.getContentType(), StandardCharsets.US_ASCII));
            Bitmap restored = BitmapFactory.decodeByteArray(first.getData(), 0, first.getDataLength());
            assertTrue(restored.getWidth() <= limits.width && restored.getHeight() <= limits.height);
            restored.recycle();
            PduPart second = request.getBody().getPart(2);
            assertEquals("video/mp4", new String(second.getContentType(), StandardCharsets.US_ASCII));
            try (FileOutputStream out = new FileOutputStream(encoded)) { out.write(second.getData()); }
            MediaExtractor extractor = new MediaExtractor();
            try {
                extractor.setDataSource(encoded.getPath());
                java.util.List<String> tracks = new java.util.ArrayList<>();
                for (int i = 0; i < extractor.getTrackCount(); i++) {
                    MediaFormat format = extractor.getTrackFormat(i);
                    tracks.add(format.getString(MediaFormat.KEY_MIME));
                    assertTrue(format.getLong(MediaFormat.KEY_DURATION) >= 2_800_000);
                }
                assertTrue(tracks.toString(), tracks.containsAll(Arrays.asList("video/avc", "audio/mp4a-latm")));
            } finally { extractor.release(); }
            PduPart untouched = new PduPart();
            limits.prepare(context, Collections.singletonList(new MmsMedia.Item(context,
                    new VideoAttachment(Uri.fromFile(encoded)), untouched)), (int) encoded.length());
            assertArrayEquals(second.getData(), untouched.getData());
            assertArrayEquals("Photo and video".getBytes(StandardCharsets.UTF_8), request.getBody().getPart(3).getData());
        } finally { photo.delete(); video.delete(); encoded.delete(); }
    }

    @Test public void smallPngKeepsItsOriginalBytesAndContentType() throws Exception {
        File photo = File.createTempFile("small", ".png", context.getCacheDir());
        try {
            Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
            try (FileOutputStream out = new FileOutputStream(photo)) { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)); }
            bitmap.recycle();
            PduPart part = new PduPart();
            new MmsMedia(null).prepare(context, Collections.singletonList(new MmsMedia.Item(context,
                    new ImageAttachment(Uri.fromFile(photo)), part)), (int) photo.length());
            assertEquals("image/png", new String(part.getContentType(), StandardCharsets.US_ASCII));
            assertArrayEquals(Files.readAllBytes(photo.toPath()), part.getData());
        } finally { photo.delete(); }
    }
}
