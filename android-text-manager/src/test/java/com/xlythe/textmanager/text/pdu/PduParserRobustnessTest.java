package com.xlythe.textmanager.text.pdu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.xlythe.textmanager.text.util.CharacterSets;
import com.xlythe.textmanager.text.util.EncodedStringValue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Every PDU the carrier hands over is untrusted. Each caller catches the parser's runtime exceptions,
 * and Android does not run its asserts, so only other throwables would escape into the app.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class PduParserRobustnessTest {
    // A well-formed MMS notification, the PDU a WAP push carries, that the tests truncate and corrupt.
    private static final byte[] NOTIFICATION = {
            (byte) 0x8c, (byte) 0x82, // M-Notification.ind
            (byte) 0x98, 't', 'x', '1', 0, // Transaction-Id
            (byte) 0x8d, (byte) 0x92, // MMS-Version 1.2
            (byte) 0x89, 0x0e, (byte) 0x80, '+', '1', '6', '5', '0', '5', '5', '5', '0', '1', '2', '3', 0, // From
            (byte) 0x8a, (byte) 0x80, // Message-Class personal
            (byte) 0x8e, 0x02, 0x10, 0x00, // Message-Size
            (byte) 0x88, 0x05, (byte) 0x81, 0x03, 0x01, 0x51, (byte) 0x80, // Expiry, relative
            (byte) 0x83, 'h', 't', 't', 'p', ':', '/', '/', 'm', 'm', 's', '/', '1', 0, // Content-Location
    };

    @Test
    public void composedMessageRoundTrips() {
        GenericPdu parsed = new PduParser(sendRequest(), true).parse();

        assertTrue(parsed instanceof SendReq);
        SendReq request = (SendReq) parsed;
        assertEquals(2, request.getTo().length);
        assertEquals("Hi", request.getSubject().getString());
        assertEquals(3, request.getBody().getPartsNum());
        assertEquals("héllo ☃", new String(request.getBody().getPartByContentId("<text>").getData(),
                StandardCharsets.UTF_8));
    }

    @Test
    public void notificationParses() {
        NotificationInd notification = (NotificationInd) new PduParser(NOTIFICATION, true).parse();

        assertNotNull(notification);
        assertEquals("http://mms/1", new String(notification.getContentLocation(), StandardCharsets.US_ASCII));
        assertEquals("+16505550123", notification.getFrom().getString());
    }

    @Test
    public void truncatedPdusOnlyFailInWaysCallersHandle() {
        List<String> failures = new ArrayList<>();
        for (byte[] pdu : Arrays.asList(sendRequest(), NOTIFICATION)) {
            for (int length = 0; length < pdu.length; length++) {
                parse(Arrays.copyOf(pdu, length), "truncated to " + length, failures);
            }
        }
        assertTrue(summary(failures), failures.isEmpty());
    }

    @Test
    public void corruptBytesOnlyFailInWaysCallersHandle() {
        List<String> failures = new ArrayList<>();
        byte[][] replacements = {{0}, {(byte) 0x7f}, {(byte) 0x80}, {(byte) 0xff}, {0x1f}};
        for (byte[] pdu : Arrays.asList(sendRequest(), NOTIFICATION)) {
            for (int index = 0; index < pdu.length; index++) {
                for (byte[] replacement : replacements) {
                    byte[] corrupt = pdu.clone();
                    corrupt[index] = replacement[0];
                    parse(corrupt, "byte " + index + " = " + (replacement[0] & 0xff), failures);
                }
            }
        }
        assertTrue(summary(failures), failures.isEmpty());
    }

    private static void parse(byte[] pdu, String description, List<String> failures) {
        try {
            new PduParser(pdu, true).parse();
        } catch (RuntimeException | AssertionError handled) {
            // Callers catch runtime exceptions, and Android does not run asserts.
        } catch (Throwable thrown) {
            failures.add(description + ": " + thrown);
        }
    }

    private static String summary(List<String> failures) {
        return failures.size() + " malformed PDUs escaped the parser, e.g. "
                + failures.subList(0, Math.min(5, failures.size()));
    }

    private static byte[] sendRequest() {
        SendReq request = new SendReq();
        request.addTo(new EncodedStringValue("+16505550123"));
        request.addTo(new EncodedStringValue("ada@example.com"));
        request.setSubject(new EncodedStringValue("Hi"));
        request.setDate(1_700_000_000L);
        PduBody body = new PduBody();
        PduPart smil = part("application/smil", "<smil>",
                "<smil><body><par><text src=\"text.txt\"/></par></body></smil>".getBytes(StandardCharsets.UTF_8));
        // The composer requires every part to carry a name, file name or content location.
        smil.setContentLocation("smil.xml".getBytes(StandardCharsets.US_ASCII));
        body.addPart(smil);
        PduPart text = part("text/plain", "<text>", "héllo ☃".getBytes(StandardCharsets.UTF_8));
        text.setCharset(CharacterSets.UTF_8);
        text.setContentLocation("text.txt".getBytes(StandardCharsets.US_ASCII));
        body.addPart(text);
        PduPart image = part("image/jpeg", "<image>", new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xd9});
        image.setName("photo.jpg".getBytes(StandardCharsets.US_ASCII));
        image.setFilename("photo.jpg".getBytes(StandardCharsets.US_ASCII));
        body.addPart(image);
        request.setBody(body);
        byte[] bytes = new PduComposer(RuntimeEnvironment.getApplication(), request).make();
        assertNotNull(bytes);
        return bytes;
    }

    private static PduPart part(String type, String contentId, byte[] data) {
        PduPart part = new PduPart();
        part.setContentType(type.getBytes(StandardCharsets.US_ASCII));
        part.setContentId(contentId.getBytes(StandardCharsets.US_ASCII));
        part.setData(data);
        return part;
    }
}
