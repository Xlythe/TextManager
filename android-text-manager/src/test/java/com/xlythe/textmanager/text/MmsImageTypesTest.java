package com.xlythe.textmanager.text;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import com.xlythe.textmanager.text.pdu.PduPart;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * Every image type the composer takes goes out as one MMS can carry: JPEG, PNG and GIF as they
 * are when they fit, and anything else, or a GIF that doesn't fit, as a still JPEG, or PNG when it
 * has transparency. The part's content type always names what its bytes are. Robolectric's
 * graphics can't decode HEIF or AVIF, so those are checked on a device instead.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric's native graphics, which decode and encode real image bytes, start at Android 8.
@Config(minSdk = 26, manifest = Config.NONE)
public class MmsImageTypesTest {
    private final Context context = RuntimeEnvironment.getApplication();

    /** The carrier's limits when it publishes none: 300 KB and 640x480. */
    private final MmsMedia fallback = new MmsMedia(null);

    private final List<File> files = new ArrayList<>();

    @After
    public void deleteFiles() {
        for (File file : files) file.delete();
    }

    @Test
    public void aJpegThatFitsIsSentAsItIs() throws IOException {
        PduPart part = send("photo.jpg");
        assertEquals("image/jpeg", type(part));
        assertArrayEquals(resource("photo.jpg"), part.getData());
    }

    @Test
    public void smallerPhotoQualityMakesOrdinaryPhotosSmaller() throws IOException {
        Bitmap original = Bitmap.createBitmap(600, 450, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        try {
            assertTrue(original.compress(Bitmap.CompressFormat.JPEG, 90, jpeg));
        } finally {
            original.recycle();
        }
        Uri uri = Uri.fromFile(file("quality.jpg", jpeg.toByteArray()));
        PduPart part = new PduPart();
        MmsMedia.Item item = new MmsMedia.Item(context, new ImageAttachment(uri, Attachment.Type.HIGH_RES_IMAGE), part);
        MmsPhotoQuality.SMALLER.select(context);
        try {
            fallback.prepare(context, Collections.singletonList(item), fallback.maxBytes);
        } finally {
            MmsPhotoQuality.AUTOMATIC.select(context);
        }
        Bitmap resized = decode(part);
        try {
            assertEquals(480, resized.getWidth());
            assertEquals(360, resized.getHeight());
            assertTrue(part.getDataLength() <= 128 * 1024);
        } finally {
            resized.recycle();
        }
    }

    @Test
    public void aPngThatFitsIsSentAsItIs() throws IOException {
        PduPart part = send("cutout.png");
        assertEquals("image/png", type(part));
        assertArrayEquals(resource("cutout.png"), part.getData());
    }

    @Test
    public void aGifThatFitsIsSentAsItIs() throws IOException {
        PduPart part = send("small.gif");
        assertEquals("image/gif", type(part));
        assertArrayEquals(resource("small.gif"), part.getData());
    }

    @Test
    public void aTransparentWebpBecomesPng() throws IOException {
        PduPart part = send("cutout.webp");
        assertEquals("image/png", type(part));
        assertTrue("The cut-out keeps its transparency", decode(part).hasAlpha());
    }

    @Test
    public void anOpaqueWebpBecomesJpeg() throws IOException {
        assertEquals("image/jpeg", type(send("photo.webp")));
    }

    @Test
    public void anAnimatedWebpGoesAsItsFirstFrame() throws IOException {
        PduPart part = send("anim.webp");
        assertEquals("image/png", type(part));
        Bitmap frame = decode(part);
        assertEquals(160, frame.getWidth());
        assertEquals(160, frame.getHeight());
    }

    @Test
    public void aBmpBecomesJpeg() throws IOException {
        assertEquals("image/jpeg", type(send("photo.bmp")));
    }

    @Test
    public void aGifLargerThanTheCarrierAllowsGoesAsAStill() throws IOException {
        PduPart part = send("sticker512.gif");
        assertEquals("image/jpeg", type(part));
        Bitmap still = decode(part);
        assertTrue("It's scaled to the carrier's 640x480", still.getWidth() <= 640 && still.getHeight() <= 480);
    }

    @Test
    public void aGifOverItsShareOfTheMessageGoesAsAStill() throws IOException {
        int share = resource("small.gif").length - 1;
        PduPart part = send("small.gif", share);
        assertFalse("image/gif".equals(type(part)));
        assertTrue("It fits its share", part.getData().length <= share);
    }

    @Test
    public void anImageNothingCanDecodeIsRefused() {
        File svg = file("drawing.svg", "<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes(StandardCharsets.UTF_8));
        IOException failure = assertThrows(IOException.class, () -> send(Uri.fromFile(svg), fallback.maxBytes));
        assertEquals("Unsupported MMS image", failure.getMessage());
    }

    /** Sends the named sample within the whole message's limit. */
    private PduPart send(String name) throws IOException {
        return send(name, fallback.maxBytes);
    }

    private PduPart send(String name, int share) throws IOException {
        return send(Uri.fromFile(file(name, resource(name))), share);
    }

    /** Prepares an image as the composer sends it, and checks its type names its bytes. */
    private PduPart send(Uri uri, int share) throws IOException {
        PduPart part = new PduPart();
        MmsMedia.Item item = new MmsMedia.Item(context, new ImageAttachment(uri, Attachment.Type.HIGH_RES_IMAGE), part);
        fallback.prepare(context, Collections.singletonList(item), share);
        assertEquals("The part's type is what its bytes decode as", type(part), sniff(part.getData()));
        return part;
    }

    private static String type(PduPart part) {
        return new String(part.getContentType(), StandardCharsets.US_ASCII);
    }

    private static String sniff(byte[] data) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        return bounds.outMimeType;
    }

    private static Bitmap decode(PduPart part) {
        return BitmapFactory.decodeByteArray(part.getData(), 0, part.getData().length);
    }

    private File file(String name, byte[] data) {
        File file = new File(context.getCacheDir(), name);
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(data);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        files.add(file);
        return file;
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = MmsImageTypesTest.class.getResourceAsStream("/mms/" + name)) {
            if (in == null) throw new IOException("Missing sample " + name);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }
}
