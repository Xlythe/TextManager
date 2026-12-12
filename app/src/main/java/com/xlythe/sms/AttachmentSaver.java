package com.xlythe.sms;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.xlythe.textmanager.text.Attachment;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lets the reader choose where to save the original bytes of an MMS attachment. */
public final class AttachmentSaver {
    private static final String PENDING_ATTACHMENT = "mms_attachment_to_save";

    private final ComponentActivity activity;
    private final State state;
    private final ActivityResultLauncher<Intent> picker;

    AttachmentSaver(ComponentActivity activity) {
        this.activity = activity;
        state = new ViewModelProvider(activity).get(State.class);
        picker = activity.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            Attachment attachment = state.savedState.remove(PENDING_ATTACHMENT);
            Intent data = result.getData();
            Uri destination = data == null ? null : data.getData();
            if (attachment != null && result.getResultCode() == Activity.RESULT_OK && destination != null) {
                state.save(activity.getApplicationContext(), attachment, destination);
                Toast.makeText(activity, R.string.saving_attachment, Toast.LENGTH_SHORT).show();
            }
        });
        state.result.observe(activity, message -> {
            if (message == null) return;
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
            state.result.setValue(null);
        });
    }

    public static boolean canSave(Attachment attachment) {
        return attachment != null && attachment.getUri() != null && !Uri.EMPTY.equals(attachment.getUri());
    }

    void choose(List<Attachment> attachments) {
        List<Attachment> available = new ArrayList<>();
        for (Attachment attachment : attachments) {
            if (canSave(attachment)) available.add(attachment);
        }
        if (available.isEmpty()) return;
        if (available.size() == 1) {
            chooseDestination(available.get(0));
            return;
        }
        CharSequence[] names = new CharSequence[available.size()];
        for (int i = 0; i < available.size(); i++) {
            Attachment attachment = available.get(i);
            String name = sourceName(activity, attachment);
            names[i] = activity.getString(R.string.save_attachment_choice, i + 1,
                    filename(activity, name, mimeType(activity, attachment, name)));
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.save_attachment)
                .setItems(names, (dialog, which) -> chooseDestination(available.get(which)))
                .show();
    }

    void chooseDestination(Attachment attachment) {
        if (!canSave(attachment) || state.savedState.contains(PENDING_ATTACHMENT)) return;
        if (state.copying) {
            Toast.makeText(activity, R.string.saving_attachment, Toast.LENGTH_SHORT).show();
            return;
        }
        String name = sourceName(activity, attachment);
        String mime = mimeType(activity, attachment, name);
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mime)
                .putExtra(Intent.EXTRA_TITLE, filename(activity, name, mime));
        state.savedState.set(PENDING_ATTACHMENT, attachment);
        try {
            picker.launch(create);
        } catch (ActivityNotFoundException unavailable) {
            state.savedState.remove(PENDING_ATTACHMENT);
            Toast.makeText(activity, R.string.save_attachment_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private static String mimeType(Context context, Attachment attachment, String name) {
        // Some attachment types return the format used when sending, rather than the part's format.
        String mime = null;
        try {
            mime = context.getContentResolver().getType(attachment.getUri());
            if (mime == null || "application/octet-stream".equalsIgnoreCase(mime)) {
                int extensionStart = name == null ? -1 : name.lastIndexOf('.');
                if (extensionStart >= 0) {
                    mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                            name.substring(extensionStart + 1).toLowerCase(Locale.ROOT));
                }
                if (mime == null || "application/octet-stream".equalsIgnoreCase(mime)) {
                    mime = attachment.getMimeType(context);
                }
            }
        } catch (RuntimeException unavailable) {
            // The picker can still open if the source provider can't supply metadata.
        }
        if (mime == null) return "application/octet-stream";
        int parameter = mime.indexOf(';');
        String type = (parameter < 0 ? mime : mime.substring(0, parameter)).trim().toLowerCase(Locale.ROOT);
        return type.isEmpty() ? "application/octet-stream" : type;
    }

    private static String sourceName(Context context, Attachment attachment) {
        Uri uri = attachment.getUri();
        String name = null;
        if (ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            try (Cursor metadata = context.getContentResolver().query(uri,
                    new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (metadata != null && metadata.moveToFirst()) {
                    int column = metadata.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (column >= 0) name = metadata.getString(column);
                }
            } catch (RuntimeException unavailable) {
                // A provider may offer a stream without display-name metadata.
            }
        } else {
            name = uri.getLastPathSegment();
        }
        if (name != null) {
            name = name.replace('\\', '/');
            name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").trim();
        }
        return name;
    }

    private static String filename(Context context, String name, String mime) {
        if (name == null || name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            name = context.getString(R.string.saved_attachment_name);
        }
        String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        if (extension != null && name.lastIndexOf('.') <= 0) name += "." + extension;
        return name;
    }

    static void copyAttachment(Context context, Attachment attachment, Uri destination) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        try (InputStream input = attachment.asStream(context);
                OutputStream output = resolver.openOutputStream(destination)) {
            if (output == null) throw new IOException("The destination provider did not open a stream");
            byte[] buffer = new byte[32 * 1024];
            int bytesRead;
            while ((bytesRead = input.read(buffer)) != -1) {
                output.write(buffer, 0, bytesRead);
            }
        } catch (IOException | SecurityException | IllegalArgumentException failure) {
            try {
                DocumentsContract.deleteDocument(resolver, destination);
            } catch (IOException | RuntimeException unavailable) {
                failure.addSuppressed(unavailable);
            }
            throw failure;
        }
    }

    /** Keeps a picker request and its save alive through activity recreation. */
    public static final class State extends ViewModel {
        private final SavedStateHandle savedState;
        private final MutableLiveData<Integer> result = new MutableLiveData<>();
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final Handler main = new Handler(Looper.getMainLooper());
        private boolean copying;

        public State(SavedStateHandle savedState) {
            this.savedState = savedState;
        }

        void save(Context context, Attachment attachment, Uri destination) {
            copying = true;
            worker.execute(() -> {
                int message;
                try {
                    copyAttachment(context, attachment, destination);
                    message = R.string.attachment_saved;
                } catch (IOException | SecurityException | IllegalArgumentException failure) {
                    message = R.string.save_attachment_failed;
                }
                int status = message;
                main.post(() -> {
                    copying = false;
                    result.setValue(status);
                });
            });
        }

        @Override
        protected void onCleared() {
            worker.shutdown();
        }
    }
}
