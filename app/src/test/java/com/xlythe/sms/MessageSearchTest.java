package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.database.MatrixCursor;
import android.text.Spanned;
import android.text.style.StyleSpan;

import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.adapter.MessageAdapter;
import com.xlythe.textmanager.text.Text;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class MessageSearchTest {
    @Test
    public void anExcerptIncludesAndEmphasizesAMatchLateInTheMessage() {
        String body = new String(new char[240]).replace('\0', 'x') + "We’ll meet at the lake.";
        Spanned excerpt = (Spanned) MessageSearchActivity.snippet(body, "Lake");
        StyleSpan[] matches = excerpt.getSpans(0, excerpt.length(), StyleSpan.class);

        assertTrue(excerpt.toString().startsWith("…"));
        assertEquals(1, matches.length);
        assertEquals("lake", excerpt.subSequence(excerpt.getSpanStart(matches[0]),
                excerpt.getSpanEnd(matches[0])).toString());
    }

    @Test
    public void theConversationAnchorDistinguishesSmsAndMmsWithTheSameId() {
        MatrixCursor rows = new MatrixCursor(new String[] {
                "transport_type", "_id", "thread_id", "date", "address", "body", "type", "status",
                "msg_box", "st"
        });
        rows.addRow(new Object[] {"sms", 5L, 42L, 10_000L, "2025550191", "Earlier SMS", 1, 0, 1, 0});
        rows.addRow(new Object[] {"mms", 5L, 42L, 20L, null, null, 1, 0, 1, 0});
        MessageAdapter messages = new MessageAdapter(RuntimeEnvironment.getApplication(),
                new Text.TextCursor(rows, null));

        assertEquals(0, messages.findMessagePosition(MessageAdapter.stableId(5L, false)));
        assertEquals(1, messages.findMessagePosition(MessageAdapter.stableId(5L, true)));
        assertEquals(RecyclerView.NO_POSITION,
                messages.findMessagePosition(MessageAdapter.stableId(6L, false)));
        rows.close();
    }
}
