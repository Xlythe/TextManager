package com.xlythe.textmanager.text.util;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.telephony.TelephonyManager;

import androidx.core.app.RemoteInput;

import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.VideoAttachment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Respond-via-message and share intents arrive in every shape callers have used over the years. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class MessageUtilsTest {
    // Recipients are looked up as contacts through it.
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void recipientsComeFromTheUriBeforeAnyExtra() {
        Intent intent = new Intent(TelephonyManager.ACTION_RESPOND_VIA_MESSAGE,
                Uri.parse("smsto:+16505550123,+16505550124?body=ignored"))
                .putExtra(Intent.EXTRA_PHONE_NUMBER, "+10000000000");

        assertArrayEquals(new String[] {"+16505550123", "+16505550124"}, MessageUtils.getRecipients(intent));
    }

    @Test
    public void unicodeDigitsInTheUriBecomeAsciiDigits() {
        Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:١٢٣;٤٥"));

        assertArrayEquals(new String[] {"123", "45"}, MessageUtils.getRecipients(intent));
    }

    @Test
    public void recipientsFallBackToExtras() {
        assertArrayEquals(new String[] {"1", "2"},
                MessageUtils.getRecipients(new Intent().putExtra(Intent.EXTRA_PHONE_NUMBER, "1;2")));
        assertArrayEquals(new String[] {"+16505550123"},
                MessageUtils.getRecipients(new Intent().putExtra("address", "+16505550123")));
        assertArrayEquals(new String[] {"ada@example.com"},
                MessageUtils.getRecipients(new Intent().putExtra(Intent.EXTRA_EMAIL, "ada@example.com")));
        assertNull(MessageUtils.getRecipients(new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))));
    }

    @Test
    public void bodyPrefersTextThenRemoteInputThenUriThenSmsBody() {
        assertEquals("text", MessageUtils.getBody(new Intent().putExtra(Intent.EXTRA_TEXT, "text")));

        Intent reply = new Intent();
        Bundle results = new Bundle();
        results.putCharSequence(Intent.EXTRA_TEXT, "spoken");
        RemoteInput.addResultsToIntent(
                new RemoteInput[] {new RemoteInput.Builder(Intent.EXTRA_TEXT).build()}, reply, results);
        assertEquals("spoken", MessageUtils.getBody(reply));

        assertEquals("héllo there", MessageUtils.getBody(new Intent(Intent.ACTION_SENDTO,
                Uri.parse("smsto:1?subject=x&body=h%C3%A9llo%20there"))));
        assertEquals("legacy", MessageUtils.getBody(new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:1"))
                .putExtra("sms_body", "legacy")));
        assertNull(MessageUtils.getBody(new Intent()));
    }

    @Test
    public void attachmentsFollowTheirMimeType() {
        Uri stream = Uri.parse("content://media/1");
        Attachment image = MessageUtils.getAttachment(new Intent().setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, stream));
        assertTrue(image instanceof ImageAttachment);
        assertEquals(stream, image.getUri());
        assertTrue(MessageUtils.getAttachment(new Intent().setDataAndType(stream, "video/mp4"))
                instanceof VideoAttachment);
        assertNull(MessageUtils.getAttachment(new Intent().setDataAndType(stream, "audio/ogg")));
        assertNull(MessageUtils.getAttachment(new Intent().setData(stream)));
    }

    @Test
    public void parseNeedsARecipientAndSomethingToSend() {
        assertNull(MessageUtils.parse(context, null));
        assertNull(MessageUtils.parse(context, new Intent().putExtra(Intent.EXTRA_TEXT, "nobody to send to")));
        assertNull(MessageUtils.parse(context, new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:1"))));

        Text text = MessageUtils.parse(context, new Intent(TelephonyManager.ACTION_RESPOND_VIA_MESSAGE,
                Uri.parse("smsto:+16505550123")).putExtra(Intent.EXTRA_TEXT, "Can't talk now"));

        assertEquals("Can't talk now", text.getBody());
    }
}
