package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.role.RoleManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.core.view.ContentInfoCompat;
import androidx.core.view.ViewCompat;

import com.xlythe.textmanager.text.QueuedSends;
import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.TestThreads;
import com.xlythe.textmanager.text.Text;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowRoleManager;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * A photo pasted into a conversation waits in the composer as a thumbnail, with a button that takes
 * it out, until Send sends it with the text. The role checks need Android 10's RoleManager.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class}, qualifiers = "w411dp-h891dp", minSdk = 29)
public class ComposerTrayTest {
    // Two photos a keyboard or another app could offer.
    private static final Uri BEACH = Uri.parse("content://test.photos/photo/beach");
    private static final Uri HARBOUR = Uri.parse("content://test.photos/photo/harbour");

    // The application the activity runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    // The conversation the test opened. It's closed after each test, because a conversation left
    // on screen keeps its notifications from posting in the tests that follow.
    private ActivityController<MessageActivity> controller;

    // The texts the conversation queued to send.
    private QueuedSends sends;

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS);
        // Fetch is the default SMS app, so Send can be enabled.
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        ShadowRoleManager roles = Shadow.extract(context.getSystemService(RoleManager.class));
        roles.addAvailableRole(RoleManager.ROLE_SMS);
        roles.addHeldRole(RoleManager.ROLE_SMS);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            MessageActivityTest.NoConversations provider = new MessageActivityTest.NoConversations(new ArrayList<>());
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
        ShadowContentResolver resolver = shadowOf(context.getContentResolver());
        resolver.registerInputStream(BEACH, new ByteArrayInputStream(new byte[] {(byte) 0xFF, (byte) 0xD8, 1}));
        resolver.registerInputStream(HARBOUR, new ByteArrayInputStream(new byte[] {(byte) 0xFF, (byte) 0xD8, 2}));
        // What's queued is caught and never sent.
        sends = QueuedSends.install(context);
    }

    @After
    public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
    }

    @Test
    public void aPastedPhotoWaitsAsAThumbnailAndSendTakesItWithTheText() {
        MessageActivity activity = open();

        paste(activity, BEACH);

        assertNull("No dialog asks first", ShadowDialog.getLatestDialog());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.composer_photos_scroll).getVisibility());
        assertEquals(1, thumbnails(activity).getChildCount());
        assertTrue("A photo alone can be sent", activity.findViewById(R.id.send).isEnabled());
        assertTrue("Nothing went out before Send", sends.all().isEmpty());
        Uri copy = activity.getTray().getPhotos().get(0);

        field(activity).setText("look at this");
        assertTrue(activity.findViewById(R.id.send).performClick());
        View list = activity.findViewById(R.id.list);
        int effect = Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY;
        assertEquals(effect, shadowOf(list).lastHapticFeedbackPerformed());

        List<Text> sent = sent(1);
        assertEquals(1, sent.size());
        assertEquals("look at this", sent.get(0).getBody());
        assertEquals(1, sent.get(0).getAttachments().size());
        assertEquals(copy, sent.get(0).getAttachments().get(0).getUri());
        assertEquals(View.GONE, activity.findViewById(R.id.composer_photos_scroll).getVisibility());
        assertTrue("The send still reads the copy", new File(copy.getPath()).exists());
        assertFalse(activity.findViewById(R.id.send).isEnabled());
    }

    @Test
    public void twoPhotosGoOutInOneMessage() {
        MessageActivity activity = open();

        paste(activity, BEACH);
        paste(activity, HARBOUR);
        assertEquals(2, thumbnails(activity).getChildCount());
        activity.send();

        List<Text> sent = sent(1);
        assertEquals(1, sent.size());
        assertTrue(TextUtils.isEmpty(sent.get(0).getBody()));
        assertEquals(2, sent.get(0).getAttachments().size());
    }

    @Test
    public void removingAPhotoDeletesItsCopyAndLeavesNothingToSend() {
        MessageActivity activity = open();
        paste(activity, BEACH);
        Uri copy = activity.getTray().getPhotos().get(0);

        thumbnails(activity).getChildAt(0).findViewById(R.id.remove).performClick();

        assertEquals(View.GONE, activity.findViewById(R.id.composer_photos_scroll).getVisibility());
        assertFalse(new File(copy.getPath()).exists());
        assertFalse(activity.findViewById(R.id.send).isEnabled());
    }

    @Test
    public void aRotationKeepsThePhotoWaiting() {
        paste(open(), BEACH);

        controller.recreate();
        idle();

        assertEquals(1, thumbnails(controller.get()).getChildCount());
        assertTrue(controller.get().findViewById(R.id.send).isEnabled());
    }

    @Test
    public void closingTheConversationDiscardsWaitingPhotos() {
        MessageActivity activity = open();
        paste(activity, BEACH);
        Uri copy = activity.getTray().getPhotos().get(0);

        activity.finish();
        controller.pause().stop().destroy();
        controller = null;

        assertFalse(new File(copy.getPath()).exists());
    }

    private MessageActivity open() {
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Intent open = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, latest));
        controller = Robolectric.buildActivity(MessageActivity.class, open).setup();
        idle();
        return controller.get();
    }

    /** Pastes a photo into the field and waits until its copy is waiting in the composer. */
    private static void paste(MessageActivity activity, Uri photo) {
        int before = activity.getTray().getPhotos().size();
        ClipData clip = new ClipData(new ClipDescription("photo", new String[] {"image/jpeg"}),
                new ClipData.Item(photo));
        ViewCompat.performReceiveContent(field(activity),
                new ContentInfoCompat.Builder(clip, ContentInfoCompat.SOURCE_CLIPBOARD).build());
        // The copy is made on a thread of its own, then handed back to the main thread.
        long deadline = System.currentTimeMillis() + 5000;
        while (activity.getTray().getPhotos().size() == before && System.currentTimeMillis() < deadline) {
            idle();
            Thread.yield();
        }
        assertEquals(before + 1, activity.getTray().getPhotos().size());
    }

    private static EditText field(MessageActivity activity) {
        return activity.findViewById(R.id.edit_text);
    }

    private static ViewGroup thumbnails(MessageActivity activity) {
        return activity.findViewById(R.id.composer_photos);
    }

    /**
     * What's been queued, once count texts have been or a few seconds have passed. A send looks up
     * who's in the conversation on a background thread before it queues the text.
     */
    private List<Text> sent(int count) {
        long deadline = System.currentTimeMillis() + 5000;
        while (sends.all().size() < count && System.currentTimeMillis() < deadline) {
            idle();
            Thread.yield();
        }
        idle();
        return sends.all();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }
}
