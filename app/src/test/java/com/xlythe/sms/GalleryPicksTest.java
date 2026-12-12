package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.role.RoleManager;
import android.content.ContentProvider;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.provider.MediaStore;
import android.telephony.SubscriptionManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.xlythe.sms.util.ColorUtils;
import com.xlythe.swap.SwapEditText;

import com.xlythe.textmanager.text.Attachment;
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
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowRoleManager;
import org.robolectric.shadows.ShadowSubscriptionManager;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Photos and videos picked in the gallery panel wait in the composer, numbered in the panel by the
 * order they were picked, until Send sends them with the text. The role checks need Android 10.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class}, qualifiers = "w411dp-h891dp", minSdk = 29)
public class GalleryPicksTest {
    // The gallery's newest photo, then its newest video, as the panel lists them.
    private static final Uri PHOTO = Uri.parse("content://media/external/images/media/1");
    private static final Uri VIDEO = Uri.parse("content://media/external/video/media/2");

    // The application the activity runs in.
    private final Application context = RuntimeEnvironment.getApplication();

    // The gallery items the app tried to delete, which must stay empty: picks are the gallery's own.
    private final List<Uri> deletedMedia = new ArrayList<>();

    // The conversation the test opened.
    private ActivityController<MessageActivity> controller;

    // The texts the conversation queued to send.
    private QueuedSends sends;

    @Before
    public void setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS,
                Manifest.permission.ACCESS_MEDIA_LOCATION);
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(context).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO);
        } else {
            shadowOf(context).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        ShadowRoleManager roles = Shadow.extract(context.getSystemService(RoleManager.class));
        roles.addAvailableRole(RoleManager.ROLE_SMS);
        roles.addHeldRole(RoleManager.ROLE_SMS);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            register(authority, new MessageActivityTest.NoConversations(new ArrayList<>()));
        }
        register(MediaStore.AUTHORITY, new Gallery(deletedMedia));
        sends = QueuedSends.install(context);
    }

    @After
    public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
    }

    @Test
    public void tappingAPhotoPicksItIntoTheComposer() {
        MessageActivity activity = openGallery();

        item(activity, 0).performClick();
        idle();

        assertEquals(Arrays.asList(PHOTO), activity.getTray().getPhotos());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.composer_photos_scroll).getVisibility());
        assertEquals("1", badge(activity, 0));
        assertEquals("", badge(activity, 1));
        assertTrue("A pick alone can be sent", activity.findViewById(R.id.send).isEnabled());
        assertTrue("Nothing went out before Send", sends.all().isEmpty());
    }

    @Test
    public void tappingAPickAgainTakesItBackOutWithoutDeletingIt() {
        MessageActivity activity = openGallery();
        item(activity, 0).performClick();
        idle();

        item(activity, 0).performClick();
        idle();

        assertTrue(activity.getTray().isEmpty());
        assertEquals("", badge(activity, 0));
        assertFalse(activity.findViewById(R.id.send).isEnabled());
        assertTrue("The gallery keeps its photo", deletedMedia.isEmpty());
    }

    @Test
    public void picksAreNumberedInTheOrderTheyWerePicked() {
        MessageActivity activity = openGallery();

        item(activity, 1).performClick();
        item(activity, 0).performClick();
        idle();

        assertEquals(Arrays.asList(VIDEO, PHOTO), activity.getTray().getPhotos());
        assertEquals("2", badge(activity, 0));
        assertEquals("1", badge(activity, 1));
    }

    @Test
    public void takingAPickOutOfTheComposerUnpicksItInTheGallery() {
        MessageActivity activity = openGallery();
        item(activity, 0).performClick();
        idle();

        ((ViewGroup) activity.findViewById(R.id.composer_photos)).getChildAt(0)
                .findViewById(R.id.remove).performClick();
        idle();

        assertTrue(activity.getTray().isEmpty());
        assertEquals("", badge(activity, 0));
        assertTrue("The gallery keeps its photo", deletedMedia.isEmpty());
    }

    @Test
    public void sendSendsThePhotoAndTheVideoInOneMessage() {
        MessageActivity activity = openGallery();
        item(activity, 0).performClick();
        item(activity, 1).performClick();
        idle();

        activity.send();

        List<Text> sent = sent(1);
        assertEquals(1, sent.size());
        List<Attachment> attachments = sent.get(0).getAttachments();
        assertEquals(2, attachments.size());
        assertEquals(PHOTO, attachments.get(0).getUri());
        assertEquals(Attachment.Type.HIGH_RES_IMAGE, attachments.get(0).getType());
        assertEquals(VIDEO, attachments.get(1).getUri());
        assertEquals(Attachment.Type.VIDEO, attachments.get(1).getType());
        assertTrue(activity.getTray().isEmpty());
        assertEquals("", badge(activity, 0));
    }

    @Test
    public void theFirstPickBringsASendButtonWithTheCount() {
        MessageActivity activity = openGallery();
        assertEquals("a send button with nothing to send", View.GONE, sendPicks(activity).getVisibility());

        item(activity, 0).performClick();
        idle();

        ExtendedFloatingActionButton send = sendPicks(activity);
        assertEquals(View.VISIBLE, send.getVisibility());
        assertTrue("the count is hidden", send.isExtended());
        assertEquals("1", send.getText().toString());
        assertEquals("Send 1 attachment", send.getContentDescription().toString());
        // In the conversation's colour.
        assertEquals(ColorUtils.conversationFill(activity, 42),
                send.getBackgroundTintList().getDefaultColor());

        item(activity, 1).performClick();
        idle();

        assertEquals("2", send.getText().toString());
        assertEquals("Send 2 attachments", send.getContentDescription().toString());

        item(activity, 0).performClick();
        item(activity, 1).performClick();
        // Once it has animated away.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));

        assertEquals("a send button with nothing to send", View.GONE, send.getVisibility());
    }

    @Test
    public void theSendButtonSendsEveryPickAndTheTypedTextThenClosesThePanel() {
        MessageActivity activity = openGallery();
        SwapEditText field = activity.findViewById(R.id.edit_text);
        field.setText("the view from here");
        item(activity, 0).performClick();
        item(activity, 1).performClick();
        idle();

        sendPicks(activity).performClick();
        idle();

        List<Text> sent = sent(1);
        assertEquals(1, sent.size());
        assertEquals("the view from here", sent.get(0).getBody());
        assertEquals(2, sent.get(0).getAttachments().size());
        assertTrue(activity.getTray().isEmpty());
        assertFalse("the panel stayed open", field.getFragmentVisibility());
        assertEquals("the field didn't come back", View.VISIBLE, field.getVisibility());
        assertEquals("", field.getText().toString());
    }

    @Test
    public void pickingTheSendingSimKeepsAnMmsTogetherAndCancelKeepsThePanel() {
        shadowOf(context).grantPermissions(Manifest.permission.READ_PHONE_STATE);
        ShadowSubscriptionManager subscriptions = Shadow.extract(context.getSystemService(SubscriptionManager.class));
        subscriptions.setActiveSubscriptionInfos(
                ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder().setId(4)
                        .setSimSlotIndex(0).setDisplayName("Personal").buildSubscriptionInfo(),
                ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder().setId(7)
                        .setSimSlotIndex(1).setDisplayName("Work").buildSubscriptionInfo());
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        MessageActivity activity = openGallery();
        item(activity, 0).performClick();
        item(activity, 1).performClick();
        idle();

        sendPicks(activity).performClick();
        SendSimPickerTest.popup(activity).dismiss();
        idle();
        SwapEditText field = activity.findViewById(R.id.edit_text);
        assertTrue(field.getFragmentVisibility());
        assertEquals(Arrays.asList(PHOTO, VIDEO), activity.getTray().getPhotos());
        assertTrue(sends.all().isEmpty());

        sendPicks(activity).performClick();
        SendSimPickerTest.choose(SendSimPickerTest.popup(activity), 1);
        List<Text> queued = sent(1);
        assertEquals(1, queued.size());
        assertEquals(7, queued.get(0).getSubscriptionId());
        assertEquals(2, queued.get(0).getAttachments().size());
        assertFalse(field.getFragmentVisibility());
    }

    @Test
    public void backClosesThePanelAndKeepsThePicksWaiting() {
        MessageActivity activity = openGallery();
        item(activity, 0).performClick();
        idle();

        activity.getOnBackPressedDispatcher().onBackPressed();
        idle();

        SwapEditText field = activity.findViewById(R.id.edit_text);
        assertFalse("the panel stayed open", field.getFragmentVisibility());
        assertEquals(1, activity.getTray().getPhotos().size());
        assertTrue("back sent the pick", sends.all().isEmpty());
    }

    @Test
    public void filesStageEvenWithoutGalleryAccessWhenThePanelClosesDuringBrowse() {
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(context).denyPermissions(Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO);
        } else {
            shadowOf(context).denyPermissions(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        MessageActivity activity = showGallery();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.layout_permissions).getVisibility());
        Uri photo = Uri.parse("content://test.documents/image/album");
        Uri video = Uri.parse("content://test.documents/video/album");
        register(photo.getAuthority(), new Gallery(deletedMedia));
        ShadowContentResolver resolver = shadowOf(context.getContentResolver());
        resolver.registerInputStream(photo, new ByteArrayInputStream(new byte[] {1, 2, 3}));
        resolver.registerInputStream(video, new ByteArrayInputStream(new byte[] {4, 5, 6}));
        ClipData files = ClipData.newUri(context.getContentResolver(), "Album", photo);
        files.addItem(new ClipData.Item(video));
        Intent result = new Intent();
        result.setClipData(files);

        ShadowActivity.IntentForResult picker = launchBrowse(activity);
        activity.getOnBackPressedDispatcher().onBackPressed();
        idle();
        SwapEditText field = activity.findViewById(R.id.edit_text);
        assertFalse(field.getFragmentVisibility());
        returnFromBrowse(activity, picker, Activity.RESULT_OK, result);
        long deadline = System.currentTimeMillis() + 5000;
        while (activity.isImportingFiles() && System.currentTimeMillis() < deadline) {
            idle();
            Thread.yield();
        }

        assertEquals(2, activity.getTray().getPhotos().size());
        for (Uri copy : activity.getTray().getPhotos()) {
            assertEquals("file", copy.getScheme());
            assertEquals(3, new File(copy.getPath()).length());
        }
        assertTrue(sends.all().isEmpty());
        activity.send();
        List<Text> queued = sent(1);
        assertEquals(1, queued.size());
        List<Attachment> parts = queued.get(0).getAttachments();
        assertEquals(2, parts.size());
        assertEquals(Attachment.Type.HIGH_RES_IMAGE, parts.get(0).getType());
        assertEquals(Attachment.Type.VIDEO, parts.get(1).getType());
        assertTrue(deletedMedia.isEmpty());
    }

    @Test
    public void cancellingBrowseKeepsTheLocalPickAndDoesNotSend() {
        MessageActivity activity = openGallery();
        item(activity, 0).performClick();

        returnFromBrowse(activity, launchBrowse(activity), Activity.RESULT_CANCELED, null);

        assertEquals(Arrays.asList(PHOTO), activity.getTray().getPhotos());
        assertTrue(sends.all().isEmpty());
    }

    private static ShadowActivity.IntentForResult launchBrowse(MessageActivity activity) {
        View browse = activity.findViewById(R.id.browse_files);
        assertTrue(browse.isShown());
        assertTrue(browse.performClick());
        ShadowActivity.IntentForResult picker = shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(picker);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.intent.getAction());
        assertTrue(picker.intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false));
        assertEquals(Arrays.asList("image/*", "video/*"),
                Arrays.asList(picker.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)));
        return picker;
    }

    private static void returnFromBrowse(MessageActivity activity, ShadowActivity.IntentForResult picker,
            int resultCode, Intent result) {
        assertTrue(activity.getActivityResultRegistry().dispatchResult(picker.requestCode, resultCode, result));
        idle();
    }

    /** The gallery panel's send button. */
    private static ExtendedFloatingActionButton sendPicks(MessageActivity activity) {
        ExtendedFloatingActionButton send = activity.findViewById(R.id.send_picks);
        assertNotNull("The gallery isn't showing", send);
        return send;
    }

    /** Opens the conversation, then its gallery panel, and waits for the gallery to list. */
    private MessageActivity openGallery() {
        MessageActivity activity = showGallery();
        // The gallery is read on a loader's thread, then listed on the main thread.
        long deadline = System.currentTimeMillis() + 5000;
        while (list(activity) == null || list(activity).getAdapter() == null
                || list(activity).getAdapter().getItemCount() < 2) {
            assertTrue("The gallery never listed", System.currentTimeMillis() < deadline);
            idle();
            Thread.yield();
        }
        idle();
        return activity;
    }

    private MessageActivity showGallery() {
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Intent open = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, latest));
        controller = Robolectric.buildActivity(MessageActivity.class, open).setup();
        idle();
        MessageActivity activity = controller.get();
        activity.findViewById(R.id.attach).performClick();
        idle();
        activity.findViewById(R.id.gallery).performClick();
        idle();
        return activity;
    }

    /** The gallery's list. The composer's attachment row has the same id, and comes first. */
    private static RecyclerView list(MessageActivity activity) {
        RecyclerView list = findList(activity.getWindow().getDecorView());
        assertNotNull("The gallery isn't showing", list);
        return list;
    }

    private static RecyclerView findList(View view) {
        if (view instanceof RecyclerView && view.getId() == R.id.attachments) {
            return (RecyclerView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                RecyclerView list = findList(group.getChildAt(i));
                if (list != null) {
                    return list;
                }
            }
        }
        return null;
    }

    /** The gallery's item at position, once the list has laid out what the last pick changed. */
    private static View item(MessageActivity activity, int position) {
        idle();
        RecyclerView.ViewHolder holder = list(activity).findViewHolderForAdapterPosition(position);
        assertNotNull("The gallery's item " + position + " isn't on screen", holder);
        return holder.itemView;
    }

    private static String badge(MessageActivity activity, int position) {
        return ((TextView) item(activity, position).findViewById(R.id.pick)).getText().toString();
    }

    private void register(String authority, ContentProvider provider) {
        ProviderInfo info = new ProviderInfo();
        info.authority = authority;
        provider.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal(authority, provider);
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

    /** The phone's gallery: one photo, then one video, newest first. */
    static final class Gallery extends ContentProvider {
        // Where each delete is recorded, owned by the test.
        private final List<Uri> deleted;

        Gallery(List<Uri> deleted) {
            this.deleted = deleted;
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            MatrixCursor rows = new MatrixCursor(new String[] {
                    MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE});
            rows.addRow(new Object[] {1, MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE});
            rows.addRow(new Object[] {2, MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO});
            return rows;
        }

        @Override
        public String getType(Uri uri) {
            return uri.getPath() != null && uri.getPath().contains("/video/") ? "video/mp4" : "image/jpeg";
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            return 0;
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            deleted.add(uri);
            return 1;
        }
    }
}
