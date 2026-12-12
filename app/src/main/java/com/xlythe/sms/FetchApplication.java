package com.xlythe.sms;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.View;

import com.xlythe.sms.codes.CodeCleanupJob;
import com.xlythe.sms.util.InteractionHaptics;
import com.xlythe.textmanager.text.ScheduledMessageAlarm;
import com.xlythe.textmanager.text.TextManager;

import java.util.LinkedHashSet;
import java.util.Set;

/** Registers Fetch's video codec and delivers send failures to the foreground window. */
public final class FetchApplication extends Application implements Application.ActivityLifecycleCallbacks {
    private final Set<Activity> resumedActivities = new LinkedHashSet<>();

    @Override public void onCreate() {
        super.onCreate();
        TextManager manager = TextManager.getInstance(this);
        manager.setMmsVideoEncoder(new MmsVideoTranscoder());
        manager.setSendFailureListener(this::onSendFailed);
        CodeCleanupJob.ensureScheduled(this);
        ScheduledMessageAlarm.restorePending(this);
        registerActivityLifecycleCallbacks(this);
    }

    void onSendFailed() {
        for (Activity activity : resumedActivities) {
            View window = activity.getWindow().peekDecorView();
            if (window != null && window.hasWindowFocus()) {
                InteractionHaptics.reject(window);
                return;
            }
        }
    }

    @Override public void onActivityResumed(Activity activity) {
        resumedActivities.add(activity);
    }

    @Override public void onActivityPaused(Activity activity) {
        resumedActivities.remove(activity);
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
