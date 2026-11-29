package com.xlythe.textmanager.text;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import androidx.exifinterface.media.ExifInterface;

import com.xlythe.textmanager.text.mms.MmsPduStore;
import com.xlythe.textmanager.text.pdu.PduPart;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Prepare outgoing media against the limits of the SIM that will actually send the PDU. */
final class MmsMedia {
    private static final Charset ASCII = Charset.forName("US-ASCII");
    final int maxBytes;
    final int width;
    final int height;

    MmsMedia(Bundle config) {
        maxBytes = Math.min(MmsPduStore.MAX_PDU_BYTES, positive(config, "maxMessageSize", 300 * 1024));
        width = positive(config, "maxImageWidth", 640);
        height = positive(config, "maxImageHeight", 480);
    }

    private static int positive(Bundle config, String key, int fallback) {
        int value = config == null ? 0 : config.getInt(key);
        return value > 0 ? value : fallback;
    }

    static MmsMedia forSubscription(int subscription) {
        Bundle config = null;
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                config = SendService.resolveSmsManager(subscription).getCarrierConfigValues();
            } catch (RuntimeException unavailable) {
                Log.w("TextManager", "Using fallback MMS limits", unavailable);
            }
        }
        return new MmsMedia(config);
    }

    static boolean adaptable(Attachment a) {
        return a instanceof ImageAttachment || a instanceof VideoAttachment;
    }

    static final class Item {
        final Attachment attachment;
        final PduPart part;
        final long length;
        final Uri source;

        Item(Context context, Attachment attachment, PduPart part) {
            this.attachment = attachment;
            this.part = part;
            Uri uri = attachment.getUri();
            source = uri.getScheme() == null ? Uri.fromFile(new File(uri.getPath())) : uri;
            long size = -1;
            try (AssetFileDescriptor fd = context.getContentResolver().openAssetFileDescriptor(source, "r")) {
                if (fd != null) size = fd.getLength();
            } catch (IOException | RuntimeException ignored) {
                // Providers may expose a readable stream with no published length.
            }
            length = size;
        }
    }

    void prepare(Context context, List<Item> media, int available) throws IOException {
        List<Item> sorted = new ArrayList<>(media);
        Collections.sort(sorted, (a, b) -> Long.valueOf(a.length < 0 ? Long.MAX_VALUE : a.length).compareTo(
                b.length < 0 ? Long.MAX_VALUE : b.length));
        for (int i = 0; i < sorted.size(); i++) {
            int share = available / (sorted.size() - i);
            if (share <= 0) throw new IOException("Attachments exceed the carrier MMS size limit");
            Item item = sorted.get(i);
            if (item.attachment instanceof ImageAttachment) image(context, item, share);
            else video(context, item, share);
            available -= item.part.getDataLength();
        }
    }

    private static void set(PduPart part, String type, byte[] bytes) {
        part.setContentType(type.getBytes(ASCII));
        part.setData(bytes);
    }

    /** An unknown-length content URI can still pass through without buffering an oversized file. */
    private static byte[] original(Context context, Item item, int limit) throws IOException {
        if (item.length > limit) return null;
        try (InputStream in = item.attachment.asStream(context)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (n > limit - out.size()) return null;
                out.write(buffer, 0, n);
            }
            if (out.size() == 0) throw new IOException("Empty media attachment");
            return out.toByteArray();
        }
    }

    private void image(Context context, Item item, int limit) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = item.attachment.asStream(context)) { BitmapFactory.decodeStream(in, null, bounds); }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("Unsupported MMS image");
        int degrees = 0;
        boolean flip = false;
        try (InputStream in = item.attachment.asStream(context)) {
            ExifInterface exif = new ExifInterface(in);
            degrees = exif.getRotationDegrees();
            flip = exif.isFlipped();
        } catch (IOException ignored) { /* Some image formats have no EXIF. */ }
        boolean sideways = degrees % 180 != 0;
        int w = sideways ? bounds.outHeight : bounds.outWidth;
        int h = sideways ? bounds.outWidth : bounds.outHeight;
        if (w <= width && h <= height && ("image/jpeg".equals(bounds.outMimeType)
                || "image/png".equals(bounds.outMimeType) || "image/gif".equals(bounds.outMimeType))) {
            byte[] data = original(context, item, limit);
            if (data != null) { set(item.part, bounds.outMimeType, data); return; }
        }
        if ("image/gif".equals(bounds.outMimeType)) throw new IOException("Animated image exceeds MMS limits");
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        // Bound the decode even for panoramas and untrusted dimensions.
        int targetWidth = Math.min(width, 4096), targetHeight = Math.min(height, 4096);
        while (w / options.inSampleSize > 2L * targetWidth || h / options.inSampleSize > 2L * targetHeight
                || (long) (w / options.inSampleSize) * (h / options.inSampleSize) > 4_194_304L) {
            options.inSampleSize *= 2;
        }
        Bitmap bitmap;
        try (InputStream in = item.attachment.asStream(context)) { bitmap = BitmapFactory.decodeStream(in, null, options); }
        if (bitmap == null) throw new IOException("Unable to decode MMS image");
        try {
            float scale = Math.min(1f, Math.min(targetWidth / (float)(sideways ? bitmap.getHeight() : bitmap.getWidth()),
                    targetHeight / (float)(sideways ? bitmap.getWidth() : bitmap.getHeight())));
            Matrix matrix = new Matrix();
            matrix.setScale(flip ? -scale : scale, scale);
            matrix.postRotate(degrees);
            Bitmap resized = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (resized != bitmap) bitmap.recycle();
            bitmap = resized;
            boolean png = bitmap.hasAlpha() && !"image/jpeg".equals(bounds.outMimeType);
            while (true) {
                for (int quality = 88; quality >= 46; quality -= 14) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    if (!bitmap.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, quality, out))
                        throw new IOException("Image encoding failed");
                    if (out.size() <= limit) { set(item.part, png ? "image/png" : "image/jpeg", out.toByteArray()); return; }
                    if (png) break;
                }
                if (bitmap.getWidth() == 1 && bitmap.getHeight() == 1) throw new IOException("No room for MMS image");
                resized = Bitmap.createScaledBitmap(bitmap, Math.max(1, bitmap.getWidth() / 2),
                        Math.max(1, bitmap.getHeight() / 2), true);
                bitmap.recycle();
                bitmap = resized;
            }
        } finally { bitmap.recycle(); }
    }

    private void video(Context context, Item item, int limit) throws IOException {
        String mime = item.attachment.getMimeType(context);
        byte[] bytes = original(context, item, limit);
        if (bytes != null && ("video/mp4".equals(mime) || "video/3gpp".equals(mime))
                && bytes.length >= 12 && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p'
                && (Build.VERSION.SDK_INT < 16 || compatibleTracks(context, item))) {
            set(item.part, mime, bytes);
            return;
        }
        MmsVideoEncoder encoder = TextManager.getInstance(context).getMmsVideoEncoder();
        if (encoder == null) throw new IOException("Video needs conversion to fit carrier MMS limits");
        File output = File.createTempFile("mms-video-", ".mp4", context.getCacheDir());
        try {
            encoder.encode(context, item.source, output, limit);
            try (InputStream in = new FileInputStream(output)) { set(item.part, "video/mp4", MmsPduStore.readBounded(in, limit)); }
        } finally { output.delete(); }
    }

    @android.annotation.TargetApi(16)
    private static boolean compatibleTracks(Context context, Item item) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(context, item.source, null);
            boolean video = false;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime == null) return false;
                if (mime.startsWith("video/")) {
                    if (!"video/avc".equals(mime) && !"video/3gpp".equals(mime) && !"video/mp4v-es".equals(mime)) return false;
                    video = true;
                } else if (mime.startsWith("audio/") && !"audio/mp4a-latm".equals(mime)
                        && !"audio/3gpp".equals(mime) && !"audio/amr-wb".equals(mime)) return false;
            }
            return video;
        } finally { extractor.release(); }
    }
}
