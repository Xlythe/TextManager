package com.xlythe.sms;

import android.app.Application;
import com.xlythe.textmanager.text.TextManager;

/** Registers Fetch's video codec for foreground and queued MMS sends. */
public final class FetchApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        TextManager.getInstance(this).setMmsVideoEncoder(new MmsVideoTranscoder());
    }
}
