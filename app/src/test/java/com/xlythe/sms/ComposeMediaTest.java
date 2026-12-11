package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;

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
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29, shadows = ShadowTextManager.class)
public class ComposeMediaTest {
    private static final Uri PHOTO = Uri.parse("content://compose.media/photo");
    private static final Uri VIDEO = Uri.parse("content://compose.media/video");
    private final Application context = RuntimeEnvironment.getApplication();
    private QueuedSends sends;

    @Before
    public void setUp() throws IOException {
        TelephonyTestSetup.install(context);
        File media = new File(context.getCacheDir(), "sample-media");
        try (FileOutputStream bytes = new FileOutputStream(media)) {
            bytes.write(new byte[] {1, 2, 3});
        }
        TelephonyTestSetup.register(context, PHOTO.getAuthority(), new MediaProvider(media));
        sends = QueuedSends.install(context);
    }

    @Test
    public void thePickerStagesPhotoAndVideoUntilSendQueuesOneMmsWithTheCaption() throws Exception {
        try (ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class).setup()) {
            ComposeActivity activity = controller.get();
            address(activity);
            ((TextView) activity.findViewById(R.id.message)).setText("Here are the clips.");
            ClipData picked = ClipData.newUri(activity.getContentResolver(), "Media", PHOTO);
            picked.addItem(new ClipData.Item(VIDEO));
            Intent result = new Intent();
            result.setClipData(picked);
            returnPickerResult(activity, Activity.RESULT_OK, result);
            awaitThumbnails(activity, 2);
            assertTrue(sends.all().isEmpty());

            tapMenu(activity, R.id.action_send);
            Text message = queuedMessage();
            assertTrue(message.isMms());
            assertEquals("Here are the clips.", message.getBody());
            List<Attachment> parts = message.getAttachments();
            assertEquals(2, parts.size());
            assertEquals(Attachment.Type.HIGH_RES_IMAGE, parts.get(0).getType());
            assertEquals(Attachment.Type.VIDEO, parts.get(1).getType());
            // Compare the serialized URIs without reparsing Windows paths as Android paths.
            File[] copies = new File(context.getCacheDir(), "composer").listFiles();
            assertNotNull(copies);
            assertEquals(2, copies.length);
            for (Attachment attachment : parts) {
                assertTrue(Arrays.stream(copies).anyMatch(copy -> copy.length() == 3
                        && Uri.fromFile(copy).equals(attachment.getUri())));
            }
        }
    }

    @Test
    public void rotationKeepsAnAttachmentAndSendWorksWithoutACaption() throws Exception {
        try (ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class).setup()) {
            address(controller.get());
            returnPickerResult(controller.get(), Activity.RESULT_OK, new Intent().setData(PHOTO));
            awaitThumbnails(controller.get(), 1);
            controller.recreate();
            ShadowLooper.idleMainLooper();
            assertEquals(1, thumbnails(controller.get()).getChildCount());
            tapMenu(controller.get(), R.id.action_send);
            Text message = queuedMessage();
            assertTrue(message.isMms());
            assertTrue(message.getBody().isEmpty());
            assertEquals(1, message.getAttachments().size());
        }
    }

    @Test
    public void cancellingThePickerLeavesTheDraftAndDoesNotSend() {
        try (ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class).setup()) {
            ComposeActivity activity = controller.get();
            TextView editor = activity.findViewById(R.id.message);
            editor.setText("A draft");
            returnPickerResult(activity, Activity.RESULT_CANCELED, null);
            assertEquals("A draft", editor.getText().toString());
            assertEquals(View.GONE, activity.findViewById(R.id.composer_photos_scroll).getVisibility());
            assertTrue(sends.all().isEmpty());
        }
    }

    private static void address(ComposeActivity activity) {
        ContactEditText to = activity.findViewById(R.id.contacts);
        to.setContacts(Collections.singletonList(
                TextManager.getInstance(activity).lookupContact("+16505550123")));
    }

    private static void returnPickerResult(ComposeActivity activity, int code, Intent data) {
        tapMenu(activity, R.id.action_attach);
        ShadowActivity.IntentForResult picker = shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(picker);
        assertTrue(activity.getActivityResultRegistry().dispatchResult(picker.requestCode, code, data));
        ShadowLooper.idleMainLooper();
    }

    private static void tapMenu(ComposeActivity activity, int item) {
        ShadowLooper.idleMainLooper();
        Toolbar toolbar = activity.findViewById(R.id.toolbar);
        assertTrue(toolbar.getMenu().performIdentifierAction(item, 0));
    }

    private static ViewGroup thumbnails(ComposeActivity activity) {
        return activity.findViewById(R.id.composer_photos);
    }

    private static void awaitThumbnails(ComposeActivity activity, int count) throws InterruptedException {
        for (int i = 0; i < 250 && thumbnails(activity).getChildCount() != count; i++) {
            ShadowLooper.idleMainLooper();
            Thread.sleep(20);
        }
        assertEquals(count, thumbnails(activity).getChildCount());
    }

    private Text queuedMessage() throws InterruptedException {
        for (int i = 0; i < 250 && sends.all().isEmpty(); i++) {
            ShadowLooper.idleMainLooper();
            Thread.sleep(20);
        }
        assertEquals(1, sends.all().size());
        return sends.all().get(0);
    }

    private static final class MediaProvider extends ContentProvider {
        private final File media;

        MediaProvider(File media) {
            this.media = media;
        }

        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return VIDEO.equals(uri) ? "video/mp4" : "image/jpeg"; }
        @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { return null; }
        @Override public Uri insert(Uri uri, ContentValues values) { return null; }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
        @Override public int delete(Uri uri, String selection, String[] args) { return 0; }

        @Override
        public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            return ParcelFileDescriptor.open(media, ParcelFileDescriptor.MODE_READ_ONLY);
        }
    }
}
