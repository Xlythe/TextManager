package com.xlythe.textmanager.text;

import android.content.Context;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Bundle;

import com.xlythe.textmanager.text.pdu.PduBody;
import com.xlythe.textmanager.text.pdu.PduHeaders;
import com.xlythe.textmanager.text.pdu.SendReq;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowMediaExtractor;
import org.robolectric.shadows.util.DataSource;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class MmsCompositionTest {
    private final Context context = RuntimeEnvironment.getApplication();

    @Test public void providerVideoAndCaptionRemainSeparateWithoutALineNumber() {
        Uri uri = Uri.parse("content://documents/document/video-42");
        ShadowContentResolver resolver = Shadow.extract(context.getContentResolver());
        byte[] video = {0, 0, 0, 12, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        ShadowMediaExtractor.addTrack(
                DataSource.toDataSource(context, uri, null),
                MediaFormat.createVideoFormat("video/avc", 320, 240), video);
        boolean[] closed = {false};
        resolver.registerInputStream(uri, new ByteArrayInputStream(video) {
            @Override public void close() { closed[0] = true; }
        });
        Text text = new Text.Builder().addRecipient(new Contact("+15555550100"))
                .attach(new VideoAttachment(uri)).message("caption").build();
        SendReq request = text.getSendRequest(context);
        PduBody parts = request.getBody();
        assertEquals(3, parts.getPartsNum());
        assertArrayEquals(video, parts.getPart(1).getData());
        assertArrayEquals("caption".getBytes(StandardCharsets.UTF_8), parts.getPart(2).getData());
        assertTrue(closed[0]);
        assertEquals(PduHeaders.FROM_INSERT_ADDRESS_TOKEN_STR, request.getFrom().getString());
    }

    @Test public void smallerCarrierLimitRejectsTheEntireMessageAndClearsPreparedBytes() throws Exception {
        File attachment = File.createTempFile("contact", ".vcf", context.getCacheDir());
        try {
            Files.write(attachment.toPath(), new byte[512]);
            Text text = new Text.Builder().addRecipient(new Contact("+15555550100"))
                    .attach(new FileAttachment(Uri.fromFile(attachment), "text/vcard"))
                    .message("Contact details").build();
            text.getSendRequest(context);
            assertNotNull(text.getByteData());
            Bundle config = new Bundle();
            // The file fits by itself, but its caption, address and multipart envelope do not.
            config.putInt("maxMessageSize", 560);
            assertThrows(IllegalArgumentException.class,
                    () -> text.getSendRequest(context, null, false, false, new MmsMedia(config)));
            assertNull(text.getByteData());
        } finally {
            attachment.delete();
        }
    }

    @Test public void fileAndSchemalessAttachmentsStillReadTheSameBytes() throws Exception {
        File file = new File(context.getCacheDir(), "clip.mp4");
        byte[] bytes = {5, 6};
        Files.write(file.toPath(), bytes);
        assertArrayEquals(bytes, new VideoAttachment(Uri.fromFile(file)).getBytes(context).get());
        // A schemeless path is how older callers stored attachments; build it so a Windows drive letter is not read as a scheme.
        Uri schemeless = new Uri.Builder().path(file.getAbsolutePath()).build();
        assertArrayEquals(bytes, new VideoAttachment(schemeless).getBytes(context).get());
    }
}
