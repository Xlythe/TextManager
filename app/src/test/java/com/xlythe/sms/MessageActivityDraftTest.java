package com.xlythe.sms;

import static org.junit.Assert.assertEquals;

import android.Manifest;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.provider.Telephony;
import android.widget.EditText;

import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.TestThreads;
import com.xlythe.textmanager.text.Text;

import androidx.work.Configuration;
import androidx.work.testing.WorkManagerTestInitHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class, MessageActivityDraftTest.LegacySms.class})
public class MessageActivityDraftTest {
    @Implements(value = Telephony.Sms.class, maxSdk = 28)
    public static class LegacySms {
        @Implementation
        protected static String getDefaultSmsPackage(Context context) {
            return context.getPackageName();
        }
    }

    // The application the activity runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    // Every activity a test opened, destroyed after it.
    private final List<ActivityController<MessageActivity>> opened = new ArrayList<>();

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            MessageActivityTest.NoConversations provider = new MessageActivityTest.NoConversations(new ArrayList<>());
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
    }

    @After
    public void tearDown() {
        for (ActivityController<MessageActivity> controller : opened) {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void aDraftIsSavedAsItIsTyped() {
        MessageActivity activity = open(42);

        composer(activity).setText("see you at");

        // Nothing has paused the activity: Android can end the app without warning.
        assertEquals("see you at", Drafts.get(context, "42"));
    }

    @Test
    public void aDraftIsBackWhenTheConversationOpensAgainWithNoSavedState() {
        composer(open(42)).setText("see you at");

        // The app is ended and its activities removed, so the conversation opens fresh.
        EditText composer = composer(open(42));

        assertEquals("see you at", composer.getText().toString());
        assertEquals(composer.length(), composer.getSelectionStart());
    }

    @Test
    public void eachConversationKeepsItsOwnDraft() {
        composer(open(42)).setText("see you at");

        assertEquals("", composer(open(43)).getText().toString());
        assertEquals("see you at", composer(open(42)).getText().toString());
    }

    @Test
    public void cancellingScheduleKeepsTheDraftInTheComposer() {
        TelephonyTestSetup.install(context);
        MessageActivity activity = open(42);
        composer(activity).setText("see you at noon");
        org.junit.Assert.assertTrue(activity.findViewById(R.id.send).performLongClick());
        Dialog picker = ShadowDialog.getLatestDialog();
        picker.findViewById(R.id.schedule_cancel).performClick();
        assertEquals("see you at noon", composer(activity).getText().toString());
        assertEquals("see you at noon", Drafts.get(context, "42"));
    }

    @Test
    public void sendingClearsTheDraft() {
        TelephonyTestSetup.install(context);
        // The message is queued and never sent: sending isn't what this test is about.
        WorkManagerTestInitHelper.initializeTestWorkManager(
                context, new Configuration.Builder().setExecutor(work -> {}).build());
        MessageActivity activity = open(42);
        composer(activity).setText("see you at noon");

        activity.send();

        assertEquals("", Drafts.get(context, "42"));
        assertEquals("", composer(open(42)).getText().toString());
    }

    @Test
    public void erasingTheTextClearsTheDraft() {
        EditText composer = composer(open(42));
        composer.setText("see you at");

        composer.setText("");

        assertEquals("", Drafts.get(context, "42"));
    }

    @Test
    public void textSharedIntoTheConversationTakesThePlaceOfTheDraft() {
        composer(open(42)).setText("see you at");
        Intent share = intent(42)
                .putExtra("address", "+16505550123")
                .putExtra(Intent.EXTRA_TEXT, "the address is");

        EditText composer = composer(start(share));

        assertEquals("the address is", composer.getText().toString());
        assertEquals("the address is", Drafts.get(context, "42"));
    }

    @Test
    public void forgettingAConversationsDraftLeavesTheOthers() {
        Drafts.put(context, "42", "see you at");
        Drafts.put(context, "43", "on my way");

        Drafts.remove(context, "42");

        assertEquals("", Drafts.get(context, "42"));
        assertEquals("on my way", Drafts.get(context, "43"));
    }

    private MessageActivity open(long threadId) {
        return start(intent(threadId));
    }

    private MessageActivity start(Intent intent) {
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, intent).setup();
        opened.add(controller);
        return controller.get();
    }

    private Intent intent(long threadId) {
        Text latest = new Text.DebugBuilder().setThreadId(threadId).setSender("+16505550123").message("hi").build();
        return new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(threadId, latest));
    }

    private static EditText composer(MessageActivity activity) {
        return activity.findViewById(R.id.edit_text);
    }
}
