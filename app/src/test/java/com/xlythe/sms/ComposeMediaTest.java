package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.telephony.SubscriptionManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;
import androidx.appcompat.widget.PopupMenu;
import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.fragment.GalleryFragment;
import com.xlythe.sms.view.ContactEditText;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.QueuedSends;
import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSubscriptionManager;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29, qualifiers = "w411dp-h891dp", shadows = ShadowTextManager.class)
public class ComposeMediaTest {
    private static final Uri PHOTO = Uri.parse("content://media/external/images/media/1");
    private static final Uri VIDEO = Uri.parse("content://media/external/video/media/2");
    private final Application context = RuntimeEnvironment.getApplication();
    private final List<Uri> deleted = new ArrayList<>();
    private QueuedSends sends;

    @Before
    public void setUp() {
        TelephonyTestSetup.install(context);
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION);
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(context).grantPermissions(
                    Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO);
        } else {
            shadowOf(context).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        TelephonyTestSetup.register(context, MediaStore.AUTHORITY, new GalleryPicksTest.Gallery(deleted));
        sends = QueuedSends.install(context);
    }

    @Test
    public void gallerySendQueuesOneMmsWithTheCaptionPhotoAndVideo() throws Exception {
        try (ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class).setup()) {
            ComposeActivity activity = controller.get();
            address(activity);
            ((TextView) activity.findViewById(R.id.message)).setText("Here are the clips.");
            tapMenu(activity, R.id.action_attach);
            GalleryFragment gallery = loadedGallery(activity);
            assertEquals(View.GONE, gallery.requireView().findViewById(R.id.browse_files).getVisibility());
            gallery.onItemClick(0);
            gallery.onItemClick(1);
            assertEquals(1, activity.pickOrder(PHOTO));
            assertEquals(2, activity.pickOrder(VIDEO));
            assertEquals(2, thumbnails(activity).getChildCount());
            assertTrue(sends.all().isEmpty());

            TextView send = gallery.requireView().findViewById(R.id.send_picks);
            assertEquals("2", send.getText().toString());
            send.performClick();
            Text message = queuedMessage();
            assertTrue(message.isMms());
            assertEquals("Here are the clips.", message.getBody());
            List<Attachment> parts = message.getAttachments();
            assertEquals(2, parts.size());
            assertEquals(PHOTO, parts.get(0).getUri());
            assertEquals(Attachment.Type.HIGH_RES_IMAGE, parts.get(0).getType());
            assertEquals(VIDEO, parts.get(1).getUri());
            assertEquals(Attachment.Type.VIDEO, parts.get(1).getType());
            assertTrue(deleted.isEmpty());
        }
    }

    @Test
    public void gallerySendUsesTheChosenSimAndDismissalKeepsTheMedia() throws Exception {
        shadowOf(context).grantPermissions(Manifest.permission.READ_PHONE_STATE);
        ShadowSubscriptionManager subscriptions = Shadow.extract(context.getSystemService(SubscriptionManager.class));
        subscriptions.setActiveSubscriptionInfos(
                ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder().setId(4)
                        .setSimSlotIndex(0).setDisplayName("Personal").buildSubscriptionInfo(),
                ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder().setId(7)
                        .setSimSlotIndex(1).setDisplayName("Work").buildSubscriptionInfo());
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SubscriptionManager.INVALID_SUBSCRIPTION_ID);

        try (ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class).setup()) {
            ComposeActivity activity = controller.get();
            address(activity);
            tapMenu(activity, R.id.action_attach);
            GalleryFragment gallery = loadedGallery(activity);
            gallery.onItemClick(1);
            View send = gallery.requireView().findViewById(R.id.send_picks);
            send.performClick();
            PopupMenu chooser = SendSimPickerTest.popup(activity);
            assertSame(send, ReflectionHelpers.getField(chooser, "mAnchor"));
            chooser.dismiss();
            ShadowLooper.idleMainLooper();
            assertEquals(1, activity.pickOrder(VIDEO));
            assertTrue(sends.all().isEmpty());

            send.performClick();
            SendSimPickerTest.choose(SendSimPickerTest.popup(activity), 1);
            Text queued = queuedMessage();
            assertTrue(queued.isMms());
            assertEquals(7, queued.getSubscriptionId());
            assertEquals(VIDEO, queued.getAttachments().get(0).getUri());
        }
    }

    @Test
    public void rotationKeepsTheOpenGalleryAndPhotoOnlyMessage() throws Exception {
        try (ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class).setup()) {
            address(controller.get());
            tapMenu(controller.get(), R.id.action_attach);
            loadedGallery(controller.get()).onItemClick(0);
            controller.recreate();
            ComposeActivity activity = controller.get();
            assertNotNull(loadedGallery(activity));
            assertEquals(View.VISIBLE, activity.findViewById(R.id.compose_gallery).getVisibility());
            assertEquals(1, thumbnails(activity).getChildCount());
            assertEquals(1, activity.pickOrder(PHOTO));
            tapMenu(activity, R.id.action_send);
            Text message = queuedMessage();
            assertTrue(message.isMms());
            assertTrue(message.getBody().isEmpty());
            assertEquals(PHOTO, message.getAttachments().get(0).getUri());
        }
    }

    @Test
    public void backClosesOnlyGalleryAndMediaNeedsARecipientBeforeSend() throws Exception {
        try (ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class).setup()) {
            ComposeActivity activity = controller.get();
            TextView editor = activity.findViewById(R.id.message);
            editor.setText("A draft");
            tapMenu(activity, R.id.action_attach);
            GalleryFragment gallery = loadedGallery(activity);
            gallery.onItemClick(0);
            assertEquals(0, activity.sendablePicks());
            assertEquals(View.GONE, gallery.requireView().findViewById(R.id.send_picks).getVisibility());
            tapMenu(activity, R.id.action_send);
            assertTrue(sends.all().isEmpty());

            activity.getOnBackPressedDispatcher().onBackPressed();
            assertNull(activity.getSupportFragmentManager().findFragmentById(R.id.compose_gallery));
            assertEquals(View.GONE, activity.findViewById(R.id.compose_gallery).getVisibility());
            assertFalse(activity.isFinishing());
            assertEquals("A draft", editor.getText().toString());
            assertEquals(1, thumbnails(activity).getChildCount());

            address(activity);
            tapMenu(activity, R.id.action_attach);
            gallery = loadedGallery(activity);
            assertEquals(1, activity.sendablePicks());
            gallery.onItemClick(0);
            assertEquals(0, activity.pickOrder(PHOTO));
            assertEquals(0, thumbnails(activity).getChildCount());
            assertTrue(deleted.isEmpty());
        }
    }

    private static void address(ComposeActivity activity) {
        ContactEditText to = activity.findViewById(R.id.contacts);
        to.setContacts(Collections.singletonList(
                TextManager.getInstance(activity).lookupContact("+16505550123")));
    }

    private static void tapMenu(ComposeActivity activity, int item) {
        ShadowLooper.idleMainLooper();
        Toolbar toolbar = activity.findViewById(R.id.toolbar);
        assertTrue(toolbar.getMenu().performIdentifierAction(item, 0));
    }

    private static GalleryFragment loadedGallery(ComposeActivity activity) throws InterruptedException {
        GalleryFragment gallery = (GalleryFragment) activity.getSupportFragmentManager()
                .findFragmentById(R.id.compose_gallery);
        assertNotNull(gallery);
        RecyclerView media = gallery.requireView().findViewById(R.id.attachments);
        for (int i = 0; i < 250 && media.getAdapter() == null; i++) {
            ShadowLooper.idleMainLooper();
            Thread.sleep(20);
        }
        assertNotNull(media.getAdapter());
        assertEquals(2, media.getAdapter().getItemCount());
        return gallery;
    }

    private static ViewGroup thumbnails(ComposeActivity activity) {
        return activity.findViewById(R.id.composer_photos);
    }

    private Text queuedMessage() throws InterruptedException {
        for (int i = 0; i < 250 && sends.all().isEmpty(); i++) {
            ShadowLooper.idleMainLooper();
            Thread.sleep(20);
        }
        assertEquals(1, sends.all().size());
        return sends.all().get(0);
    }
}
