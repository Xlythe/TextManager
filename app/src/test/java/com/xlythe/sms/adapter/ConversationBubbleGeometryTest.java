package com.xlythe.sms.adapter;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.MatrixCursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.FrameLayout;

import com.xlythe.sms.R;
import com.xlythe.sms.util.ColorUtils;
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
    public void reactionsStayOutsideTheBodyAndHideWhenTheHolderIsReused() {
        MatrixCursor rows = new MatrixCursor(new String[] {
                android.provider.Telephony.MmsSms.TYPE_DISCRIMINATOR_COLUMN,
                android.provider.Telephony.Sms.TYPE, android.provider.Telephony.Sms.BODY,
                android.provider.Telephony.Sms.ADDRESS});
        rows.addRow(new Object[]{"sms", 1, "Hello", "555"});
        rows.addRow(new Object[]{"sms", 2, "Reacted 🎉 to “Hello”", "555"});
        rows.addRow(new Object[]{"sms", 1, "Another", "555"});
        MessageAdapter adapter = new MessageAdapter(context, new Text.TextCursor(rows, null) {
            @Override public Text getText() {
                return message(getPosition() == 0 ? "Hello" : "Another", getPosition() * 90000L, true, false);
            }
        });
        assertEquals(2, adapter.getItemCount());
        MessageAdapter.MessageViewHolder holder = bind(adapter, new FrameLayout(context), 0);
        layout(holder.itemView);
        assertEquals("Hello", ((android.widget.TextView) holder.itemView.findViewById(R.id.message)).getText().toString());
        assertEquals(com.xlythe.sms.SmsReaction.CELEBRATE, holder.ownReaction());
        android.widget.TextView badge = ReflectionHelpers.getField(holder, "reactionBadge");
        assertEquals("🎉", badge.getText().toString());
        assertEquals(View.VISIBLE, badge.getVisibility());
        adapter.onBindViewHolder(holder, 1);
        assertEquals(View.GONE, badge.getVisibility());
        adapter.destroy();
    }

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
        assertCorners(first, 0, 20, 20, 6);
        assertCorners(second, 6, 20, 20, 20);
        assertCorners(reply, 20, 20, 20, 20);
        assertCorners(pending, 20, 20, 20, 20);
        assertCorners(last, 20, 20, 20, 20);
        int outgoing = ColorUtils.behindWhite(ColorUtils.getColor(context, 12));
        assertEquals(outgoing, ((GradientDrawable) reply.mFrame.getBackground()).getColor().getDefaultColor());
        assertEquals(Color.WHITE, reply.mTextView.getCurrentTextColor());
        assertEquals(2, first.itemView.getPaddingBottom() + second.itemView.getPaddingTop());
        assertEquals(12, second.itemView.getPaddingBottom() + reply.itemView.getPaddingTop());
        layout(first.itemView);
        layout(second.itemView);
        View avatar = first.itemView.findViewById(R.id.profile_image);
        View cutout = first.itemView.findViewById(R.id.incoming_bubble_tail);
        assertEquals(first.mFrame.getTop(), cutout.getTop());
        assertEquals(first.mFrame.getLeft(), cutout.getRight());
        assertTrue(cutout.getLeft() < avatar.getRight());
        assertTrue(first.mFrame.getLeft() - avatar.getRight() >= 10);
        assertTrue(first.mFrame.getHeight() > cutout.getHeight());
        assertEquals(first.mFrame.getLeft(), second.mFrame.getLeft());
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

    private static void layout(View row) {
        row.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, 400, row.getMeasuredHeight());
    }

    private static void assertCorners(MessageAdapter.MessageViewHolder holder, float tl, float tr, float br, float bl) {
        GradientDrawable background = (GradientDrawable) holder.itemView.findViewById(R.id.frame).getBackground();
        assertArrayEquals(new float[] {tl, tl, tr, tr, br, br, bl, bl}, background.getCornerRadii(), 0f);
    }
}
