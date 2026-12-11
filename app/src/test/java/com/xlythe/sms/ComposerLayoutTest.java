package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.HorizontalScrollView;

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
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Plus starts the composer's row and Send ends it. Plus swaps the field for the attachment buttons,
 * which line up from plus. Both hold in either layout direction.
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
    public void plusStartsTheRowAndSendEndsIt() {
        Row row = openComposer();

        assertEquals(row.parent.getPaddingLeft(), row.left(row.plus));
        assertTrue(row.right(row.plus) <= row.left(row.field));
        assertTrue(row.right(row.field) <= row.left(row.send));
        assertEquals(row.parent.getWidth() - row.parent.getPaddingRight(), row.right(row.send));
    }

    @Test
    public void theAttachmentsLineUpFromPlus() {
        Row row = openComposer();

        showAttachments(row);
        assertEquals(row.right(row.plus), row.left(row.attachments[0]));
        for (int i = 1; i < row.attachments.length; i++) {
            assertEquals(row.right(row.attachments[i - 1]), row.left(row.attachments[i]));
        }
    }

    @Test
    @Config(qualifiers = "+ar")
    public void rightToLeftMirrorsTheRow() {
        Row row = openComposer();

        assertEquals(row.parent.getWidth() - row.parent.getPaddingRight(), row.right(row.plus));
        assertTrue(row.left(row.plus) >= row.right(row.field));
        assertTrue(row.left(row.field) >= row.right(row.send));
        assertEquals(row.parent.getPaddingLeft(), row.left(row.send));

        showAttachments(row);
        assertEquals(row.left(row.plus), row.right(row.attachments[0]));
        for (int i = 1; i < row.attachments.length; i++) {
            assertEquals(row.left(row.attachments[i - 1]), row.right(row.attachments[i]));
        }
    }

    @Test
    public void everyButtonIsATouchTarget() {
        Row row = openComposer();
        assertTouchTarget(row.plus);
        assertTouchTarget(row.send);

        showAttachments(row);
        for (View attachment : row.attachments) {
            assertTouchTarget(attachment);
        }
    }

    @Test
    @Config(qualifiers = "w220dp-h320dp")
    public void attachmentsScrollWhenACoverWindowLeavesLessRoomForThem() {
        Row row = openComposer();
        showAttachments(row);
        HorizontalScrollView strip = controller.get().findViewById(R.id.attachments);
        assertTouchTarget(row.plus);
        for (View attachment : row.attachments) {
            assertTouchTarget(attachment);
        }
        assertTrue(strip.canScrollHorizontally(1));
        View last = row.attachments[3];
        strip.scrollTo(row.right(last), 0);
        Rect visible = new Rect();
        assertTrue(last.getGlobalVisibleRect(visible));
        assertEquals(last.getWidth(), visible.width());
    }

    /** Opens a conversation and returns its composer's row, laid out. */
    private Row openComposer() {
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Intent open = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, latest));
        controller = Robolectric.buildActivity(MessageActivity.class, open).setup();
        settle();
        MessageActivity activity = controller.get();
        int[] ids = {R.id.gallery, R.id.camera_button, R.id.sticker, R.id.mic};
        View[] attachments = new View[ids.length];
        for (int i = 0; i < ids.length; i++) {
            attachments[i] = activity.findViewById(ids[i]);
        }
        return new Row(activity.findViewById(R.id.composer_row), activity.findViewById(R.id.attach),
                activity.findViewById(R.id.edit_text), attachments, activity.findViewById(R.id.send));
    }

    /** Taps plus and checks the attachment buttons took the field's place. */
    private static void showAttachments(Row row) {
        row.plus.performClick();
        settle();
        assertEquals(View.GONE, row.field.getVisibility());
        for (View attachment : row.attachments) {
            assertTrue(attachment.isShown());
        }
    }

    private void assertTouchTarget(View view) {
        assertTrue(view.getWidth() >= dp(48));
        assertTrue(view.getHeight() >= dp(48));
    }

    /** Lets transitions, animations and layout passes finish. */
    private static void settle() {
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
    }

    private int dp(int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** The composer's row. */
    private static final class Row {
        // The row that holds plus, the field and Send.
        final ViewGroup parent;
        // The plus button, which swaps the field for the attachments.
        final View plus;
        // The text field.
        final View field;
        // The attachment buttons, in the order the layout declares them.
        final View[] attachments;
        // The send button.
        final View send;

        Row(ViewGroup parent, View plus, View field, View[] attachments, View send) {
            this.parent = parent;
            this.plus = plus;
            this.field = field;
            this.attachments = attachments;
            this.send = send;
        }

        /**
         * Where a view's left edge is laid out in the row. Rotation is left out, since plus turns
         * into a cross while the attachments show.
         */
        int left(View view) {
            int left = view.getLeft();
            for (ViewParent group = view.getParent(); group != parent; group = group.getParent()) {
                left += ((View) group).getLeft();
            }
            return left;
        }

        /** Where a view's right edge is laid out in the row. */
        int right(View view) {
            return left(view) + view.getWidth();
        }
    }
}
