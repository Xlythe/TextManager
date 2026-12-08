package com.xlythe.sms.service;

import android.annotation.TargetApi;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.service.chooser.ChooserTarget;
import android.service.chooser.ChooserTargetService;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import com.xlythe.sms.MessageActivity;
import com.xlythe.sms.drawable.AdaptiveProfileIcon;
import com.xlythe.sms.drawable.ProfileDrawable;
import com.xlythe.sms.util.BitmapUtils;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;
import com.xlythe.textmanager.text.util.Utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@TargetApi(23)
public class FetchChooserTargetService extends ChooserTargetService {
    private static final String TAG = FetchChooserTargetService.class.getSimpleName();
    public static final int SIZE = 3;

    private TextManager mManager;

    @Override
    public void onCreate() {
        super.onCreate();
        mManager = TextManager.getInstance(this);
    }

    @Override
    public List<ChooserTarget> onGetChooserTargets(ComponentName targetActivityName, IntentFilter matchedFilter) {
        Log.d(TAG, "onGetChooserTargets");
        final List<ChooserTarget> targets = new ArrayList<>();

        if (!mManager.isDefaultSmsPackage()) {
            Log.w(TAG, "We're not the default SMS app, so ignoring this event");
            // If we can't send texts, then don't have targets.
            return targets;
        }

        final ComponentName componentName = new ComponentName(this, MessageActivity.class);

        List<Thread> recentThreads = getRecentThreads();
        for (Thread thread : recentThreads) {
            final String title = getTitle(thread);
            final Icon icon = getIcon(thread);
            final float score = 1.0f - ((float) recentThreads.indexOf(thread) / recentThreads.size());
            final Bundle extras = new Bundle();
            extras.putString(MessageActivity.EXTRA_THREAD_ID, thread.getId());
            extras.putString(Intent.EXTRA_PHONE_NUMBER, getRecipients(thread));

            targets.add(new ChooserTarget(title, icon, score, componentName, extras));
        }
        Log.i(TAG, "Found " + recentThreads.size() + " recent threads.");

        return targets;
    }

    private String getTitle(Thread thread) {
        return Utils.join(", ", mManager.getMembersExceptMe(thread.getLatestMessage()).get(), Contact::getDisplayName);
    }

    private Icon getIcon(Thread thread) {
        return getIcon(this, mManager.getMembersExceptMe(thread.getLatestMessage()).get());
    }

    /**
     * From Android 8 the share sheet masks an adaptive icon to its own shape and draws any other
     * bitmap shrunk onto a white plate. Before that it draws the icon as it is, so it stays round.
     */
    @VisibleForTesting
    static Icon getIcon(Context context, Set<Contact> contacts) {
        if (Build.VERSION.SDK_INT >= 26) {
            return Icon.createWithAdaptiveBitmap(AdaptiveProfileIcon.create(context, contacts));
        }
        return Icon.createWithBitmap(BitmapUtils.toBitmap(new ProfileDrawable(context, contacts)));
    }

    private List<Thread> getRecentThreads() {
        List<Thread> recentThreads = new ArrayList<>(SIZE);
        try (Thread.ThreadCursor cursor = mManager.getThreadCursor()) {
            if (cursor.moveToFirst()) {
                do {
                    Thread thread = cursor.getThread();
                    // A conversation whose newest message can't be read has no one to share with.
                    if (thread.getLatestMessage() == null
                            || mManager.getMembersExceptMe(thread.getLatestMessage()).get().isEmpty()) {
                        Log.w(TAG, "Ignoring corrupted thread");
                        continue;
                    }
                    recentThreads.add(thread);
                } while (cursor.moveToNext() && recentThreads.size() < SIZE);
            }
        }
        return recentThreads;
    }

    private String getRecipients(Thread thread) {
        Set<Contact> contacts = mManager.getMembersExceptMe(thread.getLatestMessage()).get();
        return Utils.join(';', contacts, Contact::getNumber);
    }
}
