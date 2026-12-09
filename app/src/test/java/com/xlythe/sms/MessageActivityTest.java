package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Telephony;
import android.view.View;

import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.xlythe.sms.util.ColorUtils;
import com.xlythe.swap.SwapEditText;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.TestThreads;
import com.xlythe.textmanager.text.Text;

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
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

// A tall window, which has the field above the attachments and a bar that scrolls with the list.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class}, qualifiers = "w411dp-h891dp")
public class MessageActivityTest {
    // The status bar's height, in pixels.
    private static final int STATUS_BAR = 63;

    // The application the activity runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    // The URIs the activity updated to mark messages read, shared by the three providers.
    private final List<Uri> markedRead = new ArrayList<>();

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            NoConversations provider = new NoConversations(markedRead);
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
    }

    @Test
    public void aPanelOpenAsTheScreenRotatesIsOpenAfter() {
        // A rotation or a fold recreates the conversation.
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, openConversation()).setup();
        controller.get().findViewById(R.id.sticker).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(composer(controller).getFragmentVisibility());

        controller.recreate();
        ShadowLooper.idleMainLooper();

        assertTrue(composer(controller).getFragmentVisibility());
        controller.pause().stop().destroy();
    }

    @Test
    public void leavingTheConversationClosesItsPanel() {
        // Home, the screen going off and switching apps all stop the conversation.
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, openConversation()).setup();
        controller.get().findViewById(R.id.sticker).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(composer(controller).getFragmentVisibility());

        controller.pause().stop();

        assertFalse(composer(controller).getFragmentVisibility());
        controller.destroy();
    }

    @Test
    public void theBuiltInStickersKeepTheAttachmentRow() {
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, openConversation()).setup();

        controller.get().findViewById(R.id.sticker).performClick();
        ShadowLooper.idleMainLooper();

        assertTrue(composer(controller).getFragmentVisibility());
        assertEquals(View.VISIBLE, controller.get().findViewById(R.id.attachments).getVisibility());
        controller.pause().stop().destroy();
    }

    @Test
    public void theKeyboardTakingOverBringsTheRowBack() {
        // The keyboard, while the manager's pack row stands in for the composer's row.
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, openConversation()).setup();
        MessageActivity activity = controller.get();
        activity.findViewById(R.id.sticker).performClick();
        ShadowLooper.idleMainLooper();
        activity.setAttachmentRowHidden(true);
        assertEquals(View.GONE, activity.findViewById(R.id.composer_row).getVisibility());

        composer(controller).showKeyboard();
        ShadowLooper.idleMainLooper();

        assertEquals(View.VISIBLE, activity.findViewById(R.id.composer_row).getVisibility());
        controller.pause().stop().destroy();
    }

    @Test
    public void plusBringsTheFieldAndSendBackFromAPanel() {
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, openConversation()).setup();
        MessageActivity activity = controller.get();
        activity.findViewById(R.id.sticker).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(View.GONE, activity.findViewById(R.id.edit_text).getVisibility());

        activity.findViewById(R.id.attach).performClick();
        ShadowLooper.idleMainLooper();

        assertEquals(View.VISIBLE, activity.findViewById(R.id.edit_text).getVisibility());
        assertTrue(activity.findViewById(R.id.send).isShown());
        assertEquals(View.GONE, activity.findViewById(R.id.attachments).getVisibility());
        controller.pause().stop().destroy();
    }

    @Test
    public void closingTheStickersBringsTheRowBack() {
        // The manager's back arrow.
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, openConversation()).setup();
        MessageActivity activity = controller.get();
        activity.findViewById(R.id.sticker).performClick();
        ShadowLooper.idleMainLooper();
        activity.setAttachmentRowHidden(true);

        activity.closeStickers();
        ShadowLooper.idleMainLooper();

        assertFalse(composer(controller).getFragmentVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.composer_row).getVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.attachments).getVisibility());
        controller.pause().stop().destroy();
    }

    @Test
    public void aTappedPhotoOfSeveralOpensThatPhoto() {
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, openConversation()).setup();
        Attachment first = new ImageAttachment(Uri.parse("content://media/external/images/media/1"));
        Attachment second = new ImageAttachment(Uri.parse("content://media/external/images/media/2"));
        Text.DebugBuilder builder = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123");
        builder.addAttachment(first);
        builder.addAttachment(second);
        Text text = builder.message("two").build();

        controller.get().onAttachmentClicked(text, second);

        Intent opened = shadowOf(controller.get()).getNextStartedActivity();
        assertEquals(MediaActivity.class.getName(), opened.getComponent().getClassName());
        Attachment shown = opened.getParcelableExtra(MediaActivity.EXTRA_ATTACHMENT);
        assertEquals(second.getUri(), shown.getUri());
        controller.pause().stop().destroy();
    }

    /** Opens conversation 42, whose latest message is the only one the test needs. */
    private Intent openConversation() {
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        return new Intent(context, MessageActivity.class).putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, latest));
    }

    /** The conversation's text field, which opens the attachment panels in the keyboard's place. */
    private static SwapEditText composer(ActivityController<MessageActivity> controller) {
        return controller.get().findViewById(R.id.edit_text);
    }

    @Test
    public void aConversationDeletedSinceItsNotificationClosesInsteadOfCrashing() {
        Intent open = new Intent(context, MessageActivity.class).putExtra(MessageActivity.EXTRA_THREAD_ID, "42");

        MessageActivity activity = Robolectric.buildActivity(MessageActivity.class, open).create().get();

        assertTrue(activity.isFinishing());
    }

    @Test
    public void messagesArrivingInTheBackgroundStayUnread() {
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Intent open = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, latest));
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, open).setup();
        controller.pause().stop();
        markedRead.clear();

        // A new message lands in the conversation while it is in the background.
        context.getContentResolver().notifyChange(Telephony.MmsSms.CONTENT_CONVERSATIONS_URI, null);
        ShadowLooper.idleMainLooper();

        assertTrue(markedRead.isEmpty());
        controller.start().resume();
        assertFalse(markedRead.isEmpty());
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void theConversationsColourFillsTheStatusBar() {
        // From Android 15 the status bar is transparent and the window reaches under it.
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Intent open = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, latest));
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, open).setup();
        MessageActivity activity = controller.get();

        CoordinatorLayout root = activity.findViewById(R.id.coordinator);
        ViewCompat.dispatchApplyWindowInsets(root, new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .build());
        ShadowLooper.idleMainLooper();

        int[] toolbar = new int[2];
        activity.findViewById(R.id.toolbar).getLocationInWindow(toolbar);
        assertEquals(STATUS_BAR, toolbar[1]);
        assertEquals(ColorUtils.getDarkColor(42), ((ColorDrawable) root.getStatusBarBackground()).getColor());
        controller.pause().stop().destroy();
    }

    @Test
    public void selectingAMessageGivesTheStatusBarDarkIconsWhereTheActionBarReachesUnderIt() {
        // From Android 15 the white selection bar reaches under the transparent status bar; before
        // that the conversation's colour stays above it.
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Intent open = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, latest));
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, open).setup();
        MessageActivity activity = controller.get();
        WindowInsetsControllerCompat bars =
                WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView());

        activity.onItemLongClicked(latest);
        assertEquals(Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM, bars.isAppearanceLightStatusBars());

        // Deselecting the only message closes the selection bar.
        activity.onItemLongClicked(latest);
        assertFalse(bars.isAppearanceLightStatusBars());
        controller.pause().stop().destroy();
    }

    /** A telephony provider without conversations that records which rows are marked read. */
    public static final class NoConversations extends ContentProvider {
        // Where each update is recorded, owned by the test.
        private final List<Uri> markedRead;

        NoConversations(List<Uri> markedRead) {
            this.markedRead = markedRead;
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            return new MatrixCursor(projection == null ? new String[] {"_id"} : projection);
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            if (values.containsKey(Telephony.Sms.READ)) markedRead.add(uri);
            return 0;
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            return 0;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }
    }
}
