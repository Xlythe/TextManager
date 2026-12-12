package com.xlythe.sms;

import static androidx.test.platform.app.InstrumentationRegistry.getArguments;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Telephony;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.xlythe.textmanager.text.TextManager;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Exercises the real conversation's long-press surface without sending a message. */
@RunWith(AndroidJUnit4.class)
public class MessageActionCardDeviceTest {
    private static final String SELECTED = "Meet me at the north entrance? I found a table by the window.";

    @Test
    public void opensActionsInARealConversation() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        assumeTrue("Set Fetch as the SMS app on the test emulator",
                TextManager.getInstance(context).isDefaultSmsPackage());
        String address = "+12025550154";
        long thread = Telephony.Threads.getOrCreateThreadId(context, address);
        List<Uri> fixtures = new ArrayList<>();
        String[] bodies = {"Are we still meeting at 10?", "Yes, I just got here.",
                "Perfect, I'm a few minutes away.", SELECTED};
        long now = System.currentTimeMillis();
        try {
            for (int i = 0; i < bodies.length; i++) {
                ContentValues values = new ContentValues();
                values.put(Telephony.Sms.ADDRESS, address);
                values.put(Telephony.Sms.THREAD_ID, thread);
                values.put(Telephony.Sms.BODY, bodies[i]);
                values.put(Telephony.Sms.DATE, now - (bodies.length - i) * 60_000L);
                values.put(Telephony.Sms.READ, 1);
                Uri inserted = context.getContentResolver().insert(
                        i % 2 == 0 ? Telephony.Sms.Sent.CONTENT_URI : Telephony.Sms.Inbox.CONTENT_URI, values);
                assertNotNull(inserted);
                fixtures.add(inserted);
            }
            Intent intent = new Intent(context, MessageActivity.class)
                    .putExtra(MessageActivity.EXTRA_THREAD_ID, Long.toString(thread));
            try (ActivityScenario<MessageActivity> scenario = ActivityScenario.launch(intent)) {
                AtomicBoolean opened = new AtomicBoolean();
                long deadline = SystemClock.uptimeMillis() + 7000;
                do {
                    scenario.onActivity(activity -> {
                        RecyclerView list = activity.findViewById(R.id.list);
                        for (int i = 0; i < list.getChildCount(); i++) {
                            View row = list.getChildAt(i);
                            if (containsBody(row)) {
                                opened.set(row.performLongClick());
                                break;
                            }
                        }
                    });
                    if (!opened.get()) SystemClock.sleep(100);
                } while (!opened.get() && SystemClock.uptimeMillis() < deadline);
                assertTrue(opened.get());
                awaitLabel(context.getString(R.string.action_copy), false).recycle();
                boolean checkDetails = !"false".equals(getArguments().getString("checkDetails"));
                if (checkDetails) {
                    awaitLabel(context.getString(R.string.reaction_love), false).recycle();
                }
                capture(context, "actionScreenshot");
                if (checkDetails) {
                    AccessibilityNodeInfo details = awaitLabel(context.getString(R.string.action_details), true);
                    assertTrue(details.performAction(AccessibilityNodeInfo.ACTION_CLICK));
                    details.recycle();
                    awaitLabel(context.getString(R.string.message_details_title), false).recycle();
                    capture(context, "detailsScreenshot");
                }
            }
        } finally {
            for (Uri uri : fixtures) context.getContentResolver().delete(uri, null, null);
        }
    }

    private static boolean containsBody(View view) {
        if (view instanceof TextView) return SELECTED.contentEquals(((TextView) view).getText());
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsBody(group.getChildAt(i))) return true;
            }
        }
        return false;
    }

    private static AccessibilityNodeInfo awaitLabel(String label, boolean scroll) {
        long deadline = SystemClock.uptimeMillis() + 5000;
        do {
            AccessibilityNodeInfo root = getInstrumentation().getUiAutomation().getRootInActiveWindow();
            if (root != null) {
                List<AccessibilityNodeInfo> matches = root.findAccessibilityNodeInfosByText(label);
                for (AccessibilityNodeInfo match : matches) {
                    if (match.isVisibleToUser() && (label.equals(String.valueOf(match.getText()))
                            || label.equals(String.valueOf(match.getContentDescription())))) {
                        root.recycle();
                        return match;
                    }
                    match.recycle();
                }
                if (scroll) {
                    for (AccessibilityNodeInfo viewport : root.findAccessibilityNodeInfosByViewId(
                            "com.xlythe.sms:id/message_actions_viewport")) {
                        viewport.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                        viewport.recycle();
                    }
                }
                root.recycle();
            }
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("No visible action labeled " + label);
    }

    private static void capture(Context context, String key) throws Exception {
        String name = getArguments().getString(key);
        if (name == null) return;
        SystemClock.sleep(360);
        Bitmap screenshot = getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull(screenshot);
        try (FileOutputStream output = new FileOutputStream(new File(context.getExternalFilesDir(null), name))) {
            assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            screenshot.recycle();
        }
        SystemClock.sleep(Integer.parseInt(getArguments().getString("holdMillis", "0")));
    }
}
