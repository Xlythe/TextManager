package com.xlythe.textmanager.text;

import android.content.Context;
import android.net.Uri;
import java.io.File;
import java.io.IOException;

/** Optional encoder for apps that can resize imported videos. Called on the MMS worker thread. */
public interface MmsVideoEncoder {
    /** Write a complete AVC/AAC MP4 under the given byte limit, or throw without sending. */
    void encode(Context context, Uri source, File output, int maxBytes) throws IOException;
}
