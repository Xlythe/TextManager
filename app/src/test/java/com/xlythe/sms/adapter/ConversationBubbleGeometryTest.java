package com.xlythe.sms.adapter;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.database.MatrixCursor;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.widget.FrameLayout;

import com.xlythe.sms.R;
import com.xlythe.textmanager.text.Mock;
import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.Text;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = ShadowTextManager.class, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.LEGACY)
public class ConversationBubbleGeometryTest {
    private final Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme);

    @Test
    public void onlyConsecutiveMessagesFromTheSameDirectionShareCorners() {
        Text[] messages = {
                message("First", 1000, true, false),
                message("Second", 2000, true, false),
                message("Reply", 3000, false, false),
                message("Sending", 4000, false, true),
                message("Another reply", 5000, false, false)
        };
        MatrixCursor positions = new MatrixCursor(new String[] {"position"});
        for (int i = 0; i < messages.length; i++) positions.addRow(new Object[] {i});
        MessageAdapter adapter = new MessageAdapter(context, new Text.TextCursor(positions, null) {
            @Override public Text getText() {
                return messages[getPosition()];
            }
        });

        FrameLayout parent = new FrameLayout(context);
        MessageAdapter.MessageViewHolder first = bind(adapter, parent, 0);
        MessageAdapter.MessageViewHolder second = bind(adapter, parent, 1);
        MessageAdapter.MessageViewHolder reply = bind(adapter, parent, 2);
        MessageAdapter.MessageViewHolder pending = bind(adapter, parent, 3);
        MessageAdapter.MessageViewHolder last = bind(adapter, parent, 4);
        assertCorners(first, 20, 20, 20, 6);
        assertCorners(second, 6, 20, 20, 20);
        assertCorners(reply, 20, 20, 20, 20);
        assertCorners(pending, 20, 20, 20, 20);
        assertCorners(last, 20, 20, 20, 20);
        assertEquals(2, first.itemView.getPaddingBottom() + second.itemView.getPaddingTop());
        assertEquals(12, second.itemView.getPaddingBottom() + reply.itemView.getPaddingTop());
        adapter.destroy();
    }

    private static Text message(String body, long timestamp, boolean incoming, boolean pending) {
        Text result = new Text.DebugBuilder().setThreadId(12).setSender("+14155550121").message(body).build();
        ReflectionHelpers.setField(result, "mDate", timestamp);
        ReflectionHelpers.setField(result, "mIncoming", incoming);
        ReflectionHelpers.setField(result, "mStatus", pending
                ? Mock.Telephony.Sms.STATUS_PENDING : Mock.Telephony.Sms.STATUS_COMPLETE);
        return result;
    }

    private static MessageAdapter.MessageViewHolder bind(MessageAdapter adapter, FrameLayout parent, int index) {
        MessageAdapter.MessageViewHolder holder = adapter.createViewHolder(parent, adapter.getItemViewType(index));
        adapter.bindViewHolder(holder, index);
        return holder;
    }

    private static void assertCorners(MessageAdapter.MessageViewHolder holder, float tl, float tr, float br, float bl) {
        GradientDrawable background = (GradientDrawable) holder.itemView.findViewById(R.id.frame).getBackground();
        assertArrayEquals(new float[] {tl, tl, tr, tr, br, br, bl, bl}, background.getCornerRadii(), 0f);
    }
}
