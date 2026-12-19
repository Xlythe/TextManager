package com.xlythe.sms;

import static android.provider.Telephony.Sms.MESSAGE_TYPE_FAILED;
import static android.provider.Telephony.Sms.MESSAGE_TYPE_INBOX;
import static android.provider.Telephony.Sms.MESSAGE_TYPE_SENT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.database.MatrixCursor;
import android.provider.Telephony;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class SmsReactionTest {
    private final MatrixCursor messages = new MatrixCursor(new String[] {
            Telephony.MmsSms.TYPE_DISCRIMINATOR_COLUMN, Telephony.Sms.TYPE,
            Telephony.Sms.BODY, Telephony.Sms.ADDRESS
    });

    @Test public void aReactionAppearsOnTheNearestEarlierMatchingBubble() {
        sms(MESSAGE_TYPE_SENT, "See you soon", "4155550178");
        sms(MESSAGE_TYPE_SENT, "See you soon", "4155550178");
        sms(MESSAGE_TYPE_INBOX, "Loved “See you soon”", "4155550178");
        sms(MESSAGE_TYPE_INBOX, "Liked \"See you soon\"", "4155550119");
        messages.moveToPosition(1);

        SmsReaction.Index index = SmsReaction.index(messages);
        assertEquals(2, index.size());
        assertNull(index.emojiAt(0));
        assertEquals("❤️  👍", index.emojiAt(1));
        assertEquals(1, messages.getPosition());
    }

    @Test public void aRemovalOnlyClearsThatSendersMatchingReaction() {
        sms(MESSAGE_TYPE_SENT, "Okay", "4155550178");
        sms(MESSAGE_TYPE_INBOX, "Loved “Okay”", "4155550178");
        sms(MESSAGE_TYPE_INBOX, "Loved “Okay”", "4155550119");
        sms(MESSAGE_TYPE_INBOX, "Removed a heart from “Okay”", "4155550178");
        sms(MESSAGE_TYPE_INBOX, "One more message", "4155550178");

        SmsReaction.Index index = SmsReaction.index(messages);
        assertEquals(2, index.size());
        assertEquals("❤️", index.emojiAt(0));
        assertEquals(4, index.row(1));
    }

    @Test public void unmatchedAndFailedReactionsRemainMessages() {
        sms(MESSAGE_TYPE_INBOX, "Liked “Later”", "4155550178");
        sms(MESSAGE_TYPE_SENT, "Later", "4155550178");
        sms(MESSAGE_TYPE_FAILED, "Liked “Later”", "4155550178");
        sms(MESSAGE_TYPE_INBOX, "Liked “Later” a lot", "4155550178");

        SmsReaction.Index index = SmsReaction.index(messages);
        assertEquals(4, index.size());
        assertNull(index.emojiAt(1));
        assertEquals(2, index.row(2));
    }

    @Test public void theOutgoingTextKeepsTheQuotedMessageIntact() {
        assertEquals("Laughed at “First line\nSecond “quoted” line”",
                SmsReaction.LAUGH.message("First line\nSecond “quoted” line"));
        sms(MESSAGE_TYPE_INBOX, "First line\nSecond “quoted” line", "4155550178");
        sms(MESSAGE_TYPE_SENT, SmsReaction.LAUGH.message("First line\nSecond “quoted” line"), "4155550178");

        SmsReaction.Index index = SmsReaction.index(messages);
        assertEquals(1, index.size());
        assertEquals("😂", index.emojiAt(0));
    }

    @Test public void allPickerChoicesRoundTripAndToggleWithoutChangingTheirTarget() {
        for (SmsReaction reaction : SmsReaction.values()) {
            String quote = "Message " + reaction.name();
            int position = messages.getCount() / 3;
            sms(MESSAGE_TYPE_INBOX, quote, "555");
            sms(MESSAGE_TYPE_SENT, reaction.message(quote), "555");
            SmsReaction.Index index = SmsReaction.index(messages);
            assertEquals(position + 1, index.size());
            assertEquals(reaction.emoji, index.emojiAt(position));
            assertEquals(reaction, index.mineAt(position));
            sms(MESSAGE_TYPE_SENT, reaction.removal(quote), "555");
            assertNull(SmsReaction.index(messages).emojiAt(position));
        }
    }

    @Test public void aChangeKeepsOtherSendersAndUnrelatedTexts() {
        sms(MESSAGE_TYPE_INBOX, "Great", "555");
        sms(MESSAGE_TYPE_SENT, "Reacted 🎉 to “Great”", "555");
        sms(MESSAGE_TYPE_INBOX, "Reacted 👍 to “Great”", "555");
        sms(MESSAGE_TYPE_SENT, "Reacted 🔥 to “Great”", "555");
        sms(MESSAGE_TYPE_SENT, "Removed 🎉 from “Great”", "555");
        sms(MESSAGE_TYPE_INBOX, "Reacted badly to “Great”", "555");
        SmsReaction.Index index = SmsReaction.index(messages);
        assertEquals(2, index.size());
        assertEquals("🔥  👍", index.emojiAt(0));
        assertEquals(SmsReaction.FIRE, index.mineAt(0));
    }

    private void sms(int type, String body, String address) {
        messages.addRow(new Object[]{"sms", type, body, address});
    }
}
