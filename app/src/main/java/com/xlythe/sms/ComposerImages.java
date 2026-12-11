package com.xlythe.sms;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.Pair;
import android.view.View;
import android.webkit.MimeTypeMap;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;
import androidx.activity.ComponentActivity;
import androidx.core.view.ContentInfoCompat;
import androidx.core.view.OnReceiveContentListener;
import androidx.lifecycle.Lifecycle;

import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.VideoAttachment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Takes the images a conversation's composer is given. One from the keyboard (a sticker or a GIF)
 * goes out at once, as if it were picked from a panel. One that's pasted or dropped waits in the
 * composer until Send: an MMS can't be taken back, and pasting a screenshot into the wrong
 * conversation is worse than one more tap. Text in the same paste is left for the composer.
 *
 * Each image is copied into the cache before anything else, because the app that offered it may
 * revoke access as soon as the keyboard closes, and a message can wait a long time to be sent.
 */
public final class ComposerImages implements OnReceiveContentListener {
    /** Tags this class's log lines. */
    private static final String TAG = "ComposerImages";

    /**
     * What the composer accepts besides text: the image types MMS sends as they are (JPEG, PNG,
     * GIF), and the ones this device decodes so the send path can convert them. Android decodes
     * HEIF from 9 and AVIF from 12. Anything else would fail when sent, so it isn't claimed.
     * Never changed.
     */
    static final String[] MIME_TYPES = mimeTypes(Build.VERSION.SDK_INT);

    /** Copies images for every conversation, one at a time; its thread ends when it's idle. */
    private static final Executor COPIER =
            new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>());

    /** Where images from the keyboard go. */
    public interface Sender {
        /** Sends the image, a copy in this app's cache, to the conversation. */
        @MainThread
        void send(@NonNull Uri image);
    }

    /** Where pasted and dropped images go. */
    public interface Holder {
        /** Holds the image, a copy in this app's cache, in the composer until Send. */
        @MainThread
        void hold(@NonNull Uri image);
    }

    /** The conversation's screen. */
    private final ComponentActivity mActivity;
    /** Sends the keyboard's images. */
    private final Sender mSender;
    /** Holds pasted and dropped images in the composer. */
    private final Holder mHolder;
    /** Copies images into the cache, off the main thread. */
    private final Executor mIo;
    /** Hands copies back to the main thread. */
    private final Handler mMain = new Handler(Looper.getMainLooper());
    /**
     * The content each copy in progress came in, once per copy. A keyboard's read grant lasts
     * only as long as something refers to it, so it's held here until its copy is made.
     */
    private final List<ContentInfoCompat> mCopying = Collections.synchronizedList(new ArrayList<>());

    public ComposerImages(@NonNull ComponentActivity activity, @NonNull Sender sender, @NonNull Holder holder) {
        this(activity, sender, holder, COPIER);
    }

    @VisibleForTesting
    ComposerImages(@NonNull ComponentActivity activity, @NonNull Sender sender, @NonNull Holder holder,
                   @NonNull Executor io) {
        mActivity = activity;
        mSender = sender;
        mHolder = holder;
        mIo = io;
    }

    @MainThread
    @Nullable
    @Override
    public ContentInfoCompat onReceiveContent(@NonNull View view, @NonNull ContentInfoCompat payload) {
        ClipDescription description = payload.getClip().getDescription();
        ContentResolver resolver = mActivity.getContentResolver();
        Pair<ContentInfoCompat, ContentInfoCompat> split =
                payload.partition(item -> mimeType(resolver, description, item) != null);
        ContentInfoCompat images = split.first;
        if (images != null) {
            boolean fromKeyboard = payload.getSource() == ContentInfoCompat.SOURCE_INPUT_METHOD;
            ClipData clip = images.getClip();
            // Some apps put the same image in a clip twice; it's still one image.
            Set<Uri> seen = new HashSet<>();
            for (int i = 0; i < clip.getItemCount(); i++) {
                ClipData.Item item = clip.getItemAt(i);
                if (seen.add(item.getUri())) {
                    accept(images, item.getUri(), mimeType(resolver, description, item), fromKeyboard);
                }
            }
        }
        return split.second;
    }

    /** The image types the composer accepts on Android {@code sdk}. */
    @VisibleForTesting
    static String[] mimeTypes(int sdk) {
        List<String> types = new ArrayList<>(Arrays.asList(
                "image/jpeg", "image/png", "image/gif", "image/webp", "image/bmp", "image/x-ms-bmp"));
        if (sdk >= 28) Collections.addAll(types, "image/heic", "image/heif");
        if (sdk >= 31) types.add("image/avif");
        return types.toArray(new String[0]);
    }

    /** True if the composer accepts images of {@code type}. */
    static boolean accepted(@Nullable String type) {
        if (type == null) return false;
        for (String accepted : MIME_TYPES) {
            if (accepted.equalsIgnoreCase(type)) return true;
        }
        return false;
    }

    /** The item's image MIME type, or null if it isn't an image we can send. */
    @Nullable
    private static String mimeType(ContentResolver resolver, ClipDescription description, ClipData.Item item) {
        Uri uri = item.getUri();
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) return null;
        String type;
        try {
            type = resolver.getType(uri);
        } catch (RuntimeException e) {
            type = null;
        }
        if (type == null) {
            // Keyboards often serve content their provider won't type for us; the clip says what it is.
            for (int i = 0; i < description.getMimeTypeCount(); i++) {
                String candidate = description.getMimeType(i);
                if (accepted(candidate)) {
                    type = candidate;
                    break;
                }
            }
        }
        return accepted(type) ? type : null;
    }

    /** Copies the image that came in {@code grant}, then sends or holds it. */
    @MainThread
    private void accept(ContentInfoCompat grant, Uri uri, String mimeType, boolean fromKeyboard) {
        Context context = mActivity.getApplicationContext();
        mCopying.add(grant);
        mIo.execute(() -> {
            File copy;
            try {
                copy = copy(context, uri, mimeType);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Unable to read the image the composer was given", e);
                return;
            } finally {
                mCopying.remove(grant);
            }
            mMain.post(() -> deliver(Uri.fromFile(copy), copy, fromKeyboard));
        });
    }

    @MainThread
    private void deliver(Uri image, File copy, boolean fromKeyboard) {
        if (fromKeyboard) {
            mSender.send(image);
            return;
        }
        Lifecycle lifecycle = mActivity.getLifecycle();
        if (mActivity.isFinishing() || !lifecycle.getCurrentState().isAtLeast(Lifecycle.State.CREATED)) {
            // The composer it would wait in is gone, so it isn't sent.
            copy.delete();
            return;
        }
        mHolder.hold(image);
    }

    /** Chooses the MMS encoder for media, including copies in the app's cache. */
    static Attachment attachmentFor(Context context, Uri media) {
        String type = ContentResolver.SCHEME_FILE.equals(media.getScheme())
                ? MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                        MimeTypeMap.getFileExtensionFromUrl(media.toString()).toLowerCase(Locale.ROOT))
                : context.getContentResolver().getType(media);
        return type != null && type.startsWith("video/")
                ? new VideoAttachment(media)
                : new ImageAttachment(media, Attachment.Type.HIGH_RES_IMAGE);
    }

    /** Copies media into a cache file named with its type's extension. */
    @WorkerThread
    @VisibleForTesting
    static File copy(Context context, Uri uri, String mimeType) throws IOException {
        File dir = new File(context.getCacheDir(), "composer");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Unable to create " + dir);
        }
        String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType);
        File file = new File(dir, UUID.randomUUID() + "." + (extension == null ? "img" : extension));
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(file)) {
            if (in == null) throw new IOException("No content at " + uri);
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        } catch (IOException | RuntimeException e) {
            file.delete();
            throw e;
        }
        return file;
    }
}
