package com.xlythe.sms.fragment;

import android.Manifest;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.xlythe.sms.R;
import java.io.InputStream;
import java.io.IOException;
import java.util.Locale;

public final class CaptureLocationDialog extends DialogFragment {
    public static CaptureLocationDialog forMedia(Uri uri, boolean video) {
        CaptureLocationDialog dialog = new CaptureLocationDialog();
        Bundle args = new Bundle();
        args.putParcelable("uri", uri);
        args.putBoolean("video", video);
        dialog.setArguments(args);
        return dialog;
    }

    @NonNull @Override public Dialog onCreateDialog(Bundle state) {
        return new AlertDialog.Builder(requireContext()).setTitle(R.string.capture_location)
                .setMessage("…").setPositiveButton(android.R.string.ok, null).create();
    }

    @Override public void onStart() {
        super.onStart();
        if (!requireArguments().getBoolean("video") && Build.VERSION.SDK_INT >= 29
                && requireContext().checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            if (!requireArguments().getBoolean("asked")) {
                requireArguments().putBoolean("asked", true);
                requestPermissions(new String[]{Manifest.permission.ACCESS_MEDIA_LOCATION}, 1);
            } else {
                ((AlertDialog) requireDialog()).setMessage(getString(R.string.capture_location_denied));
            }
        } else load();
    }

    @Override public void onRequestPermissionsResult(int code, @NonNull String[] perms, @NonNull int[] result) {
        super.onRequestPermissionsResult(code, perms, result);
        if (code != 1 || getDialog() == null) return;
        if (result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED) load();
        else ((AlertDialog) requireDialog()).setMessage(getString(R.string.capture_location_denied));
    }

    private void load() {
        Context context = requireContext().getApplicationContext();
        Uri uri = requireArguments().getParcelable("uri");
        boolean video = requireArguments().getBoolean("video");
        AlertDialog dialog = (AlertDialog) requireDialog();
        new Thread(() -> {
            String location = read(context, uri, video);
            new Handler(Looper.getMainLooper()).post(() -> {
                if (dialog.isShowing()) dialog.setMessage(location);
            });
        }).start();
    }

    private static String read(Context context, Uri uri, boolean video) {
        try {
            if (video) {
                MediaMetadataRetriever media = new MediaMetadataRetriever();
                try {
                    media.setDataSource(context, uri);
                    String location = media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION);
                    if (location != null) return location;
                } finally { media.release(); }
            } else {
                Uri original = Build.VERSION.SDK_INT >= 29 ? MediaStore.setRequireOriginal(uri) : uri;
                try (InputStream input = context.getContentResolver().openInputStream(original)) {
                    float[] coordinates = new float[2];
                    if (input != null && new ExifInterface(input).getLatLong(coordinates)) {
                        return String.format(Locale.getDefault(), "%.5f°, %.5f°", coordinates[0], coordinates[1]);
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // The item may have been removed or its individual grant revoked.
        }
        return context.getString(R.string.capture_location_missing);
    }
}
