package com.xlythe.sms;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

import androidx.activity.ComponentActivity;
import androidx.core.view.ContentInfoCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.inputmethod.EditorInfoCompat;

import com.xlythe.sms.view.SendImageDialog;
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
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class})
public class ComposerImagesTest {
    // A sticker as a keyboard or a sticker app hands it over.
    private static final Uri STICKER = Uri.parse("content://test.stickers/sticker/1");
    // The sticker's bytes: the start of a GIF.
    private static final byte[] GIF = {'G', 'I', 'F', '8', '9', 'a', 1, 2, 3, 4};

    // The application the activity runs in.
    private final Application context = RuntimeEnvironment.getApplication();

    // The images handed to the sender, in order.
    private final List<Uri> sent = new ArrayList<>();

    // The screen the composer is on.
    private ActivityController<ComponentActivity> controller;

    // What's under test, copying on the calling thread.
    private ComposerImages images;

    @Before
    public void setUp() {
        ShadowContentResolver resolver = shadowOf(context.getContentResolver());
        resolver.registerInputStream(STICKER, new ByteArrayInputStream(GIF));
        controller = Robolectric.buildActivity(ComponentActivity.class).setup();
        images = new ComposerImages(controller.get(), sent::add, Runnable::run);
    }

    @Test
    public void aKeyboardStickerIsSentAtOnceAsACopy() throws IOException {
        ContentInfoCompat remaining = receive(ContentInfoCompat.SOURCE_INPUT_METHOD, image(STICKER, "image/gif"));
        shadowOf(Looper.getMainLooper()).idle();

        assertNull(remaining);
        assertNull("No confirmation for keyboard content", ShadowDialog.getLatestDialog());
        assertEquals(1, sent.size());
        File copy = new File(sent.get(0).getPath());
        assertEquals("file", sent.get(0).getScheme());
        assertEquals(new File(context.getCacheDir(), "composer"), copy.getParentFile());
        assertTrue(copy.getName().endsWith(".gif"));
        assertArrayEquals(GIF, read(copy));
    }

    @Test
    public void aPastedImageWaitsForSend() {
        receive(ContentInfoCompat.SOURCE_CLIPBOARD, image(STICKER, "image/gif"));
        shadowOf(Looper.getMainLooper()).idle();

        Dialog dialog = ShadowDialog.getLatestDialog();
        assertTrue(dialog instanceof SendImageDialog);
        assertTrue(dialog.isShowing());
        assertTrue("Nothing goes out before Send", sent.isEmpty());

        dialog.findViewById(R.id.send).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        assertFalse(dialog.isShowing());
        assertEquals(1, sent.size());
        assertTrue(new File(sent.get(0).getPath()).exists());
    }

    @Test
    public void theSameImageTwiceInOnePasteIsOneImage() {
        ClipData clip = image(STICKER, "image/gif");
        clip.addItem(new ClipData.Item(STICKER));

        ContentInfoCompat remaining = receive(ContentInfoCompat.SOURCE_CLIPBOARD, clip);
        shadowOf(Looper.getMainLooper()).idle();

        assertNull("Neither one is pasted as text", remaining);
        assertEquals(1, ShadowDialog.getShownDialogs().size());
        ShadowDialog.getLatestDialog().findViewById(R.id.send).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, sent.size());
    }

    @Test
    public void aDroppedImageThatsCancelledIsNeitherSentNorKept() {
        receive(ContentInfoCompat.SOURCE_DRAG_AND_DROP, image(STICKER, "image/gif"));
        shadowOf(Looper.getMainLooper()).idle();

        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        dialog.findViewById(R.id.cancel).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(sent.isEmpty());
        assertEquals(0, copies());
    }

    @Test
    public void backingOutOfTheConfirmationCancels() {
        receive(ContentInfoCompat.SOURCE_CLIPBOARD, image(STICKER, "image/gif"));
        shadowOf(Looper.getMainLooper()).idle();

        ShadowDialog.getLatestDialog().cancel();
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(sent.isEmpty());
        assertEquals(0, copies());
    }

    @Test
    public void leavingTheScreenClosesTheConfirmationWithoutSending() {
        receive(ContentInfoCompat.SOURCE_CLIPBOARD, image(STICKER, "image/gif"));
        shadowOf(Looper.getMainLooper()).idle();
        Dialog dialog = ShadowDialog.getLatestDialog();

        controller.pause().stop().destroy();
        shadowOf(Looper.getMainLooper()).idle();

        assertFalse(dialog.isShowing());
        assertTrue(sent.isEmpty());
        // Closing the dialog this way cancels it, which deletes the copy.
        assertEquals(0, copies());
    }

    @Test
    public void aPasteThatFinishesCopyingAfterTheScreenIsGoneIsDropped() {
        receive(ContentInfoCompat.SOURCE_CLIPBOARD, image(STICKER, "image/gif"));
        // The copy is done; the hand-off to the main thread hasn't run yet.
        controller.pause().stop().destroy();
        shadowOf(Looper.getMainLooper()).idle();

        assertNull(ShadowDialog.getLatestDialog());
        assertTrue(sent.isEmpty());
        assertEquals(0, copies());
    }

    @Test
    public void textInTheSamePasteIsLeftForTheComposer() {
        ClipData clip = new ClipData(new ClipDescription("mixed",
                new String[] {ClipDescription.MIMETYPE_TEXT_PLAIN, "image/gif"}), new ClipData.Item("hello"));
        clip.addItem(new ClipData.Item(STICKER));

        ContentInfoCompat remaining = receive(ContentInfoCompat.SOURCE_INPUT_METHOD, clip);
        shadowOf(Looper.getMainLooper()).idle();

        assertNotNull(remaining);
        assertEquals(1, remaining.getClip().getItemCount());
        assertEquals("hello", remaining.getClip().getItemAt(0).getText().toString());
        assertEquals(1, sent.size());
    }

    @Test
    public void somethingThatIsntAnImageIsLeftAlone() {
        ContentInfoCompat remaining = receive(ContentInfoCompat.SOURCE_INPUT_METHOD, image(STICKER, "application/pdf"));
        shadowOf(Looper.getMainLooper()).idle();

        assertNotNull(remaining);
        assertTrue(sent.isEmpty());
        assertEquals(0, copies());
    }

    @Test
    public void anImageTypeMmsCantCarryOrWeCantConvertIsLeftAlone() {
        ContentInfoCompat remaining = receive(ContentInfoCompat.SOURCE_INPUT_METHOD, image(STICKER, "image/svg+xml"));
        shadowOf(Looper.getMainLooper()).idle();

        assertNotNull(remaining);
        assertTrue(sent.isEmpty());
        assertEquals(0, copies());
    }

    @Test
    public void onlyTypesTheDeviceDecodesAreClaimed() {
        List<String> android8 = Arrays.asList(ComposerImages.mimeTypes(27));
        List<String> android11 = Arrays.asList(ComposerImages.mimeTypes(30));
        List<String> android12 = Arrays.asList(ComposerImages.mimeTypes(31));
        for (String type : new String[] {"image/jpeg", "image/png", "image/gif", "image/webp", "image/bmp"}) {
            assertTrue(type, android8.contains(type));
        }
        assertFalse(android8.contains("image/heic"));
        assertTrue(android11.contains("image/heic"));
        assertTrue(android11.contains("image/heif"));
        assertFalse(android11.contains("image/avif"));
        assertTrue(android12.contains("image/avif"));
        assertFalse(android12.contains("image/*"));
        assertFalse(android12.contains("image/svg+xml"));
    }

    @Test
    public void anImageThatCantBeReadIsDropped() {
        Uri missing = Uri.parse("content://test.stickers/sticker/missing");

        ContentInfoCompat remaining = receive(ContentInfoCompat.SOURCE_INPUT_METHOD, image(missing, "image/png"));
        shadowOf(Looper.getMainLooper()).idle();

        assertNull("It's still ours to drop, not the composer's to paste as text", remaining);
        assertTrue(sent.isEmpty());
        assertEquals(0, copies());
    }

    @Test
    public void theConversationsComposerTakesImagesFromTheKeyboard() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            MessageActivityTest.NoConversations provider = new MessageActivityTest.NoConversations(new ArrayList<>());
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Intent open = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, latest));
        ActivityController<MessageActivity> conversation = Robolectric.buildActivity(MessageActivity.class, open).setup();
        MessageActivity activity = conversation.get();
        EditText composer = activity.findViewById(R.id.edit_text);

        assertArrayEquals(ComposerImages.MIME_TYPES, ViewCompat.getOnReceiveContentMimeTypes(composer));
        // Fetch isn't the default SMS app here, which disables the composer, and a disabled field
        // opens no connection to the keyboard.
        composer.setEnabled(true);
        EditorInfo editorInfo = new EditorInfo();
        composer.onCreateInputConnection(editorInfo);
        assertArrayEquals("Keyboards are told they may commit images",
                ComposerImages.MIME_TYPES, EditorInfoCompat.getContentMimeTypes(editorInfo));
        // A conversation left on screen keeps its notifications from posting in the tests that follow.
        conversation.pause().stop().destroy();
    }

    private ContentInfoCompat receive(int source, ClipData clip) {
        View composer = new View(controller.get());
        return images.onReceiveContent(composer, new ContentInfoCompat.Builder(clip, source).build());
    }

    private static ClipData image(Uri uri, String mimeType) {
        return new ClipData(new ClipDescription("sticker", new String[] {mimeType}), new ClipData.Item(uri));
    }

    /** How many copies are left in the cache. */
    private int copies() {
        File[] files = new File(context.getCacheDir(), "composer").listFiles();
        return files == null ? 0 : files.length;
    }

    private static byte[] read(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int offset = 0;
            while (offset < bytes.length) {
                int read = in.read(bytes, offset, bytes.length - offset);
                if (read < 0) break;
                offset += read;
            }
            return bytes;
        }
    }
}
