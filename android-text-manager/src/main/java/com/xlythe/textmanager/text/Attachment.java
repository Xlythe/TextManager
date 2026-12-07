package com.xlythe.textmanager.text;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Parcel;
import android.os.Parcelable;
import android.provider.MediaStore;
import android.util.Log;
import android.webkit.MimeTypeMap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.xlythe.textmanager.text.util.Utils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

import static com.xlythe.textmanager.text.TextManager.DEBUG;
import static com.xlythe.textmanager.text.TextManager.TAG;

public abstract class Attachment implements com.xlythe.textmanager.Attachment, Parcelable{
    public enum Type {
        IMAGE, VIDEO, VOICE, HIGH_RES_IMAGE, FILE
    }

    private final Type mType;
    private final Uri mUri;

    public Type getType(){
        return mType;
    }

    public Uri getUri(){
        return mUri;
    }

    public Attachment(Type type) {
        mUri = Uri.EMPTY;
        mType = type;
    }

    public Attachment(Type type, Uri uri) {
        mType = type;
        mUri = uri;
    }

    protected Attachment(Parcel in) {
        mType = Type.valueOf(in.readString());

        String uri = in.readString();
        if (uri == null) {
            mUri = Uri.EMPTY;
        } else {
            mUri = Uri.parse(uri);
        }
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel out, int flags) {
        out.writeString(mType.name());
        out.writeString(mUri.toString());
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (o instanceof Attachment) {
            Attachment a = (Attachment) o;
            return Utils.equals(getType(), a.getType())
                    && Utils.equals(getUri(), a.getUri());
        }
        return false;
    }

    @Override
    public int hashCode() {
        return Utils.hashCode(getType())
                + Utils.hashCode(getUri());
    }

    @NonNull
    @Override
    public String toString() {
        return String.format("Attachment{type=%s, uri=%s}", getType(), getUri());
    }

    public InputStream asStream(Context context) throws IOException {
        Uri uri = getUri();

        if (DEBUG) {
            Log.d(TAG, "getInputStream(): " + uri);
        }

        if (uri.getScheme() == null) return new FileInputStream(uri.getPath());
        InputStream stream = openOriginal(context, uri);
        if (stream == null) stream = context.getContentResolver().openInputStream(uri);
        if (stream == null) throw new IOException("Attachment provider is unavailable");
        return stream;
    }

    /**
     * Opens gallery media with where it was taken. From Android 10 the media provider documents
     * that it removes the location unless the reader holds ACCESS_MEDIA_LOCATION and asks for the
     * original. Current releases need only the permission, but asking is the documented contract.
     */
    @Nullable
    private static InputStream openOriginal(Context context, Uri uri) {
        if (Build.VERSION.SDK_INT < 29) return null;
        if (!MediaStore.AUTHORITY.equals(uri.getAuthority())) return null;
        if (context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        try {
            return context.getContentResolver().openInputStream(MediaStore.setRequireOriginal(uri));
        } catch (IOException | SecurityException | UnsupportedOperationException e) {
            // A provider that refuses the original still serves the copy without the location.
            Log.w(TAG, "Reading the media without its original metadata", e);
            return null;
        }
    }

    static Attachment fromPart(String mime, Uri uri) {
        if (mime == null) return null;
        int parameter = mime.indexOf(';');
        mime = (parameter < 0 ? mime : mime.substring(0, parameter)).trim().toLowerCase(Locale.US);
        if (mime.startsWith("image/")) return new ImageAttachment(uri);
        if (mime.startsWith("video/")) return new VideoAttachment(uri);
        if (mime.startsWith("audio/") || "application/ogg".equals(mime)) return new VoiceAttachment(uri);
        if ("application/smil".equals(mime) || "text/plain".equals(mime) || "text/html".equals(mime)) return null;
        return new FileAttachment(uri, FileAttachment.isMediaType(mime) ? mime : "application/octet-stream");
    }

    public String getMimeType(Context context) {
        if (mType == Type.IMAGE) return "image/jpeg";
        if (mType == Type.HIGH_RES_IMAGE) return "image/png";
        String mime = context.getContentResolver().getType(mUri);
        if (mime == null) {
            String extension = MimeTypeMap.getFileExtensionFromUrl(mUri.toString());
            mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.toLowerCase(Locale.US));
        }
        if (mime != null) return mime;
        return mType == Type.VOICE ? "audio/amr" : "video/mp4";
    }

    protected static byte[] toBytes(File file) throws IOException {
        try (InputStream stream = new FileInputStream(file)) {
            return toBytes(stream);
        }
    }

    protected static byte[] toBytes(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int bytesRead = 0;
        do {
            bos.write(buffer, 0, bytesRead);
            bytesRead = is.read(buffer);
        } while (bytesRead != -1);
        return bos.toByteArray();
    }
}