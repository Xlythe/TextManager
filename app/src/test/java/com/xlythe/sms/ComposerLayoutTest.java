package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.view.View;
import android.view.ViewGroup;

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
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;

import java.util.ArrayList;

/**
 * The composer's attachment buttons line up from the start and Send sits alone at the end, in either
 * layout direction.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class}, qualifiers = "w411dp-h891dp")
public class ComposerLayoutTest {
    // The application the activity runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    // The conversation the test opened, or null. It's closed after each test, because a conversation
    // left on screen keeps its notifications from posting in the tests that follow.
    private ActivityController<MessageActivity> controller;

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS);
        // A phone with a camera shows all four attachment buttons.
        Shadows.shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true);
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
        if (controller != null) controller.pause().stop().destroy();
    }

    @Test
    public void attachmentsStartTheRowAndSendEndsIt() {
        Row row = openComposer();

        assertEquals(row.parent.getPaddingLeft(), row.attachments[0].getLeft());
        for (int i = 1; i < row.attachments.length; i++) {
            assertEquals(row.attachments[i - 1].getRight(), row.attachments[i].getLeft());
        }
        assertEquals(row.parent.getWidth() - row.parent.getPaddingRight(), row.send.getRight());
        assertTrue("Send is set apart from the attachments",
                row.send.getLeft() - row.attachments[row.attachments.length - 1].getRight() >= dp(48));
    }

    @Test
    @Config(qualifiers = "+ar")
    public void rightToLeftMirrorsTheRow() {
        Row row = openComposer();

        assertEquals(row.parent.getWidth() - row.parent.getPaddingRight(), row.attachments[0].getRight());
        for (int i = 1; i < row.attachments.length; i++) {
            assertEquals(row.attachments[i - 1].getLeft(), row.attachments[i].getRight());
        }
        assertEquals(row.parent.getPaddingLeft(), row.send.getLeft());
        assertTrue("Send is set apart from the attachments",
                row.attachments[row.attachments.length - 1].getLeft() - row.send.getRight() >= dp(48));
    }

    @Test
    public void everyButtonIsATouchTarget() {
        Row row = openComposer();

        for (View attachment : row.attachments) {
            assertTrue(attachment.getWidth() >= dp(48));
            assertTrue(attachment.getHeight() >= dp(48));
        }
        assertTrue(row.send.getWidth() >= dp(48));
        assertTrue(row.send.getHeight() >= dp(48));
    }

    /** Opens a conversation and returns its composer's buttons, laid out. */
    private Row openComposer() {
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Intent open = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, latest));
        controller = Robolectric.buildActivity(MessageActivity.class, open).setup();
        MessageActivity activity = controller.get();
        View send = activity.findViewById(R.id.send);
        int[] ids = {R.id.gallery, R.id.camera_button, R.id.sticker, R.id.mic};
        View[] attachments = new View[ids.length];
        for (int i = 0; i < ids.length; i++) {
            attachments[i] = activity.findViewById(ids[i]);
            assertEquals(View.VISIBLE, attachments[i].getVisibility());
        }
        return new Row((ViewGroup) send.getParent(), attachments, send);
    }

    private int dp(int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** The composer's button row. */
    private static final class Row {
        // The row that holds the buttons.
        final ViewGroup parent;
        // The attachment buttons, in the order the layout declares them.
        final View[] attachments;
        // The send button.
        final View send;

        Row(ViewGroup parent, View[] attachments, View send) {
            this.parent = parent;
            this.attachments = attachments;
            this.send = send;
        }
    }
}
