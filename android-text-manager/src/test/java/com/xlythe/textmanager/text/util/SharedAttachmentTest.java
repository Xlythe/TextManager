package com.xlythe.textmanager.text.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.telephony.TelephonyManager;

import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.VideoAttachment;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowPackageManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Another app chooses what a share points at, but this app is the one that reads it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class SharedAttachmentTest {
    /** The authority of a provider this app serves its own files from. */
    private static final String OWN_AUTHORITY = "com.example.own.files";

    /** The app that receives the share. */
    private final Context context = RuntimeEnvironment.getApplication();

    /** A photo in this app's private storage, which no other app can read. */
    private File privatePhoto;

    @Before
    public void setUp() throws IOException {
        privatePhoto = new File(context.getFilesDir(), "private.jpg");
        try (FileOutputStream out = new FileOutputStream(privatePhoto)) {
            out.write(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9});
        }
        ProviderInfo own = new ProviderInfo();
        own.authority = OWN_AUTHORITY;
        own.packageName = context.getPackageName();
        own.name = "OwnFileProvider";
        ((ShadowPackageManager) Shadow.extract(context.getPackageManager())).addOrUpdateProvider(own);
    }

    @Test
    public void aFileUriIntoPrivateStorageIsRefused() {
        Intent share = share(Uri.fromFile(privatePhoto), "image/jpeg");

        assertNull(MessageUtils.getAttachment(context, share));
    }

    @Test
    public void aFileUriAnywhereIsRefused() {
        assertNull(MessageUtils.getAttachment(context,
                share(Uri.parse("file:///sdcard/DCIM/Camera/photo.jpg"), "image/jpeg")));
        assertNull(MessageUtils.getAttachment(context,
                share(Uri.parse(privatePhoto.getAbsolutePath()), "image/jpeg")));
        assertNull(MessageUtils.getAttachment(context,
                share(Uri.parse("file:///sdcard/../data/data/" + context.getPackageName() + "/files/private.jpg"),
                        "video/mp4")));
    }

    @Test
    public void aContentUriFromThisAppsOwnProviderIsRefused() {
        assertNull(MessageUtils.getAttachment(context,
                share(Uri.parse("content://" + OWN_AUTHORITY + "/files/private.jpg"), "image/jpeg")));
    }

    @Test
    public void aContentUriFromAnotherAppIsAttached() {
        Uri photo = Uri.parse("content://media/external/images/media/7");
        Attachment image = MessageUtils.getAttachment(context, share(photo, "image/jpeg"));
        assertTrue(image instanceof ImageAttachment);
        assertEquals(photo, image.getUri());

        Uri video = Uri.parse("content://com.example.gallery.files/clip.mp4");
        assertTrue(MessageUtils.getAttachment(context, share(video, "video/mp4")) instanceof VideoAttachment);
    }

    @Test
    @SuppressWarnings("deprecation")
    public void theContextFreeReaderStillRefusesFileUris() {
        assertNull(MessageUtils.getAttachment(share(Uri.fromFile(privatePhoto), "image/jpeg")));
        assertNotNull(MessageUtils.getAttachment(share(Uri.parse("content://media/external/images/media/7"), "image/jpeg")));
    }

    @Test
    public void aRespondViaMessageIntentDropsAPrivateFileButKeepsItsText() {
        // The data URI carries the recipient, so the stream extra is the only attachment.
        Intent respond = new Intent(TelephonyManager.ACTION_RESPOND_VIA_MESSAGE)
                .setDataAndType(Uri.parse("smsto:+16505550123"), "image/jpeg")
                .putExtra(Intent.EXTRA_STREAM, Uri.fromFile(privatePhoto))
                .putExtra(Intent.EXTRA_TEXT, "On my way");

        Text text = MessageUtils.parse(context, respond);

        assertNotNull(text);
        assertEquals("On my way", text.getBody());
        assertNull(text.getAttachment());
    }

    @Test
    public void aShareOfOnlyAPrivateFileIsNothingToSend() {
        Intent share = share(Uri.fromFile(privatePhoto), "image/jpeg")
                .setDataAndType(Uri.parse("smsto:+16505550123"), "image/jpeg");

        assertNull(MessageUtils.parse(context, share));
    }

    private static Intent share(Uri stream, String type) {
        return new Intent(Intent.ACTION_SEND)
                .setComponent(new ComponentName("com.xlythe.sms", "com.xlythe.sms.ShareMediaActivity"))
                .setType(type)
                .putExtra(Intent.EXTRA_STREAM, stream);
    }
}
