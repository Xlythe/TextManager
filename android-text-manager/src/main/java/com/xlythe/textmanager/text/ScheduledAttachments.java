package com.xlythe.textmanager.text;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class ScheduledAttachments {
    private ScheduledAttachments() {}

    static Attachment keep(Context context, Attachment source) throws IOException {
        File directory = directory(context);
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Could not create the scheduled attachment directory");
        }
        File copy = File.createTempFile("media-", ".attachment", directory);
        boolean copied = false;
        try {
            try (InputStream input = context.getContentResolver().openInputStream(source.getUri());
                 FileOutputStream output = new FileOutputStream(copy)) {
                if (input == null) throw new IOException("Could not read the selected attachment");
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                output.getFD().sync();
            }
            copied = true;
        } finally {
            if (!copied) copy.delete();
        }
        Uri uri = Uri.fromFile(copy);
        return source.getType() == Attachment.Type.VIDEO
                ? new VideoAttachment(uri) : new ImageAttachment(uri, source.getType());
    }

    static void release(Context context, Iterable<Attachment> attachments) {
        File directory = directory(context);
        for (Attachment attachment : attachments) {
            Uri uri = attachment.getUri();
            if (!"file".equals(uri.getScheme()) || uri.getPath() == null) continue;
            File file = new File(uri.getPath());
            // Paths in the scheduled draft came from keep(). Never remove selected originals.
            if (directory.equals(file.getParentFile()) && file.getName().endsWith(".attachment")) file.delete();
        }
    }

    private static File directory(Context context) {
        return new File(context.getFilesDir(), "scheduled-attachments");
    }
}
