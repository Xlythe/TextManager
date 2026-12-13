package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.NotificationManager;
import android.app.role.RoleManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.provider.Telephony;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;

import androidx.appcompat.view.menu.MenuBuilder;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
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
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowRoleManager;

import java.util.ArrayList;
import java.util.Collections;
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
    private final List<Integer> messageTypes = new ArrayList<>();

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            NoConversations provider = new NoConversations(markedRead, messageTypes);
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
    }

    @Test
    @Config(minSdk = 29, shadows = {FakeSmartReplies.class})
    public void aSuggestionFillsADraftAndHidesTheChoices() {
        allowSending();
        messageTypes.add(Telephony.Sms.MESSAGE_TYPE_INBOX);
        FakeSmartReplies.choices = Collections.singletonList("Sounds good");
        try (ActivityController<MessageActivity> controller =
                     Robolectric.buildActivity(MessageActivity.class, openConversation()).setup()) {
            MessageActivity activity = controller.get();
            View decor = activity.getWindow().getDecorView();
            decor.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
            decor.layout(0, 0, 1080, 1920);
            ShadowLooper.idleMainLooper();
            HorizontalScrollView replies = activity.findViewById(R.id.smart_replies);
            assertEquals(View.VISIBLE, replies.getVisibility());
            View button = ((ViewGroup) replies.getChildAt(0)).getChildAt(0);
            assertTrue(button.performClick());
            assertEquals("Sounds good", composer(controller).getText().toString());
            assertEquals(View.GONE, replies.getVisibility());
        }
    }

    @Test
    @Config(minSdk = 29, qualifiers = "w780dp-h390dp", shadows = {FakeSmartReplies.class})
    public void withoutSuggestionsTheCompactComposerHasNoChipSpace() {
        allowSending();
        messageTypes.add(Telephony.Sms.MESSAGE_TYPE_INBOX);
        FakeSmartReplies.choices = Collections.emptyList();
        try (ActivityController<MessageActivity> controller =
                     Robolectric.buildActivity(MessageActivity.class, openConversation()).setup()) {
            ShadowLooper.idleMainLooper();
            View replies = controller.get().findViewById(R.id.compact_smart_replies);
            assertEquals(View.GONE, replies.getVisibility());
        }
    }

    private void allowSending() {
        ShadowRoleManager roles = Shadow.extract(context.getSystemService(RoleManager.class));
        roles.addAvailableRole(RoleManager.ROLE_SMS);
        roles.addHeldRole(RoleManager.ROLE_SMS);
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
    }

    @Implements(SmartReplies.class)
    public static final class FakeSmartReplies {
        static List<String> choices = Collections.emptyList();

        @Implementation
        protected static Task<List<String>> suggest(Context context, Text text) {
            return Tasks.forResult(choices);
        }
    }

    @Test
    public void theComposerActionsUseTheConversationAccent() {
        for (int color : ColorUtils.presets()) {
            assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(
                    Color.WHITE, ColorUtils.behindWhite(color)) >= 4.5);
        }
        assertComposerAccent(ColorUtils.behindWhite(ColorUtils.getColor(context, 42)));
        ColorUtils.setPreset(context, 42, 6);
        try {
            assertComposerAccent(ColorUtils.behindWhite(ColorUtils.getColor(6)));
        } finally {
            ColorUtils.clearPreset(context, 42);
        }
    }

    private void assertComposerAccent(int expected) {
        try (ActivityController<MessageActivity> controller =
                     Robolectric.buildActivity(MessageActivity.class, openConversation()).setup()) {
            for (int id : new int[] {R.id.send, R.id.voice_shortcut}) {
                ImageView action = controller.get().findViewById(id);
                assertEquals(expected, action.getBackgroundTintList().getDefaultColor());
                assertEquals(Color.WHITE, action.getImageTintList().getDefaultColor());
            }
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
        composer(controller).setText("An unsent reply");
        activity.findViewById(R.id.sticker).performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(activity.findViewById(R.id.edit_text).isShown());

        activity.findViewById(R.id.attach).performClick();
        ShadowLooper.idleMainLooper();

        assertTrue(activity.findViewById(R.id.edit_text).isShown());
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
    public void conversationMuteMenuReflectsTheThreadAndItsExpiry() {
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(
                MessageActivity.class, openConversation()).setup();
        try {
            MessageActivity activity = controller.get();
            Menu menu = new MenuBuilder(activity);
            activity.onCreateOptionsMenu(menu);
            activity.onPrepareOptionsMenu(menu);
            assertTrue(menu.findItem(R.id.action_mute_eight_hours).isVisible());

            activity.onOptionsItemSelected(menu.findItem(R.id.action_mute_eight_hours));
            assertTrue(ConversationNotifications.isMuted(context, "42"));
            assertFalse(ConversationNotifications.isMuted(context, "43"));
            activity.onPrepareOptionsMenu(menu);
            assertTrue(menu.findItem(R.id.action_unmute).isVisible());
            assertFalse(menu.findItem(R.id.action_mute_eight_hours).isVisible());

            activity.onOptionsItemSelected(menu.findItem(R.id.action_unmute));
            assertFalse(ConversationNotifications.isMuted(context, "42"));
            ConversationNotifications.setMutedUntil(context, "42", System.currentTimeMillis() - 1);
            activity.onPrepareOptionsMenu(menu);
            assertFalse(menu.findItem(R.id.action_unmute).isVisible());
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(minSdk = 26)
    public void openingConversationSoundSettingsUsesTheContactLabel() {
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(
                MessageActivity.class, openConversation()).setup();
        try {
            MessageActivity activity = controller.get();
            Menu menu = new MenuBuilder(activity);
            activity.onCreateOptionsMenu(menu);
            activity.onOptionsItemSelected(menu.findItem(R.id.action_conversation_notification_settings));

            Intent opened = shadowOf(activity).getNextStartedActivity();
            assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, opened.getAction());
            String channelId = opened.getStringExtra(Settings.EXTRA_CHANNEL_ID);
            assertEquals("messages:42", channelId);
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            String label = manager.getNotificationChannel(channelId).getName().toString();
            assertTrue(label.contains("555"));
        } finally {
            controller.pause().stop().destroy();
        }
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
    public void anIncomingMessageOffersAJumpWhileReadingOlderMessages() {
        messageTypes.addAll(Collections.nCopies(50, Telephony.Sms.MESSAGE_TYPE_INBOX));
        ActivityController<MessageActivity> controller =
                Robolectric.buildActivity(MessageActivity.class, openConversation()).setup();
        RecyclerView transcript = controller.get().findViewById(R.id.list);
        LinearLayoutManager layout = (LinearLayoutManager) transcript.getLayoutManager();
        View jump = controller.get().findViewById(R.id.jump_to_latest);
        transcript.scrollToPosition(0);
        ShadowLooper.idleMainLooper();
        int readingPosition = layout.findFirstVisibleItemPosition();
        assertEquals(0, readingPosition);

        // Refreshes from other conversations and outgoing messages don't show the arrow.
        refreshMessages();
        messageTypes.add(Telephony.Sms.MESSAGE_TYPE_SENT);
        refreshMessages();
        assertEquals(View.GONE, jump.getVisibility());

        messageTypes.add(Telephony.Sms.MESSAGE_TYPE_INBOX);
        refreshMessages();
        assertEquals(View.VISIBLE, jump.getVisibility());
        assertEquals(readingPosition, layout.findFirstVisibleItemPosition());

        assertTrue(jump.performClick());
        ShadowLooper.idleMainLooper();
        assertEquals(51, layout.findLastVisibleItemPosition());
        assertEquals(View.GONE, jump.getVisibility());
        controller.pause().stop().destroy();
    }

    @Test
    public void anIncomingMessageAtTheEndKeepsFollowingTheConversation() {
        messageTypes.addAll(Collections.nCopies(50, Telephony.Sms.MESSAGE_TYPE_INBOX));
        ActivityController<MessageActivity> controller =
                Robolectric.buildActivity(MessageActivity.class, openConversation()).setup();
        RecyclerView transcript = controller.get().findViewById(R.id.list);
        LinearLayoutManager layout = (LinearLayoutManager) transcript.getLayoutManager();
        View jump = controller.get().findViewById(R.id.jump_to_latest);
        transcript.scrollToPosition(49);
        ShadowLooper.idleMainLooper();

        messageTypes.add(Telephony.Sms.MESSAGE_TYPE_INBOX);
        refreshMessages();
        assertEquals(50, layout.findLastVisibleItemPosition());
        assertEquals(View.GONE, jump.getVisibility());

        transcript.scrollToPosition(0);
        ShadowLooper.idleMainLooper();
        messageTypes.add(Telephony.Sms.MESSAGE_TYPE_INBOX);
        refreshMessages();
        assertEquals(View.VISIBLE, jump.getVisibility());
        transcript.scrollToPosition(51);
        ShadowLooper.idleMainLooper();
        assertEquals(View.GONE, jump.getVisibility());
        controller.pause().stop().destroy();
    }

    private void refreshMessages() {
        context.getContentResolver().notifyChange(Telephony.MmsSms.CONTENT_CONVERSATIONS_URI, null);
        ShadowLooper.idleMainLooper();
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

    /** A test telephony provider with an empty transcript by default. */
    public static final class NoConversations extends ContentProvider {
        private final List<Uri> markedRead;
        private final List<Integer> messageTypes;

        NoConversations(List<Uri> markedRead) {
            this(markedRead, Collections.emptyList());
        }

        NoConversations(List<Uri> markedRead, List<Integer> messageTypes) {
            this.markedRead = markedRead;
            this.messageTypes = messageTypes;
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            MatrixCursor cursor = new MatrixCursor(projection == null ? new String[] {"_id"} : projection);
            if (uri.equals(Uri.withAppendedPath(Telephony.MmsSms.CONTENT_CONVERSATIONS_URI, "42"))) {
                for (int index = 0; index < messageTypes.size(); index++) {
                    cursor.newRow()
                            .add("_id", index + 1L)
                            .add("transport_type", "sms")
                            .add("thread_id", 42L)
                            .add("date", 1000L + index)
                            .add("address", "+16505550123")
                            .add("body", "Message " + (index + 1))
                            .add("type", messageTypes.get(index))
                            .add("status", Telephony.Sms.STATUS_NONE);
                }
            }
            return cursor;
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
