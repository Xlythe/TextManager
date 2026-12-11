package com.xlythe.sms;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.MimeTypeMap;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Copies picked media before the composer or a queued send loses the picker's read grant. */
public final class ComposeAttachmentImport extends ViewModel {
    private final ExecutorService copier = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<Boolean> importing = new MutableLiveData<>(false);
    private final MutableLiveData<Result> ready = new MutableLiveData<>();
    private boolean cleared;

    static final class Result {
        final List<Uri> copies;
        final boolean skippedMedia;

        Result(List<Uri> copies, boolean skippedMedia) {
            this.copies = copies;
            this.skippedMedia = skippedMedia;
        }
    }

    LiveData<Boolean> importing() {
        return importing;
    }

    boolean isImporting() {
        return Boolean.TRUE.equals(importing.getValue());
    }

    LiveData<Result> ready() {
        return ready;
    }

    void consumed() {
        ready.setValue(null);
    }

    void importMedia(Context context, List<Uri> picked) {
        if (picked.isEmpty() || isImporting()) return;
        Context app = context.getApplicationContext();
        List<Uri> sources = new ArrayList<>(new LinkedHashSet<>(picked));
        importing.setValue(true);
        copier.execute(() -> {
            List<Uri> copies = new ArrayList<>();
            for (Uri uri : sources) {
                try {
                    String type = app.getContentResolver().getType(uri);
                    if (type != null) type = type.trim().toLowerCase(Locale.ROOT);
                    if (canAttach(type)) {
                        copies.add(Uri.fromFile(ComposerImages.copy(app, uri, type)));
                    }
                } catch (IOException | RuntimeException unreadable) {
                    // An expired grant or failed copy leaves the other picks available.
                }
            }
            Result result = new Result(copies, copies.size() != sources.size());
            main.post(() -> {
                if (cleared) {
                    removeCopies(copies);
                    return;
                }
                ready.setValue(result);
                importing.setValue(false);
            });
        });
    }

    private static boolean canAttach(String type) {
        if (type == null) return false;
        if (ComposerImages.accepted(type)) return true;
        if (!type.startsWith("video/")) return false;
        String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
        String stagedType = extension == null ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return stagedType != null && stagedType.startsWith("video/");
    }

    @Override
    protected void onCleared() {
        cleared = true;
        Result result = ready.getValue();
        if (result != null) removeCopies(result.copies);
        copier.shutdown();
    }

    private static void removeCopies(List<Uri> copies) {
        for (Uri copy : copies) new File(copy.getPath()).delete();
    }
}
