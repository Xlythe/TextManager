package com.xlythe.sms;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.ScheduledMessage;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;

import java.io.IOException;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/** Scheduled messages and their actions, directly above the conversation composer. */
public final class ScheduledMessagePanel extends ScrollView {
    private static final Executor EDITS = Executors.newSingleThreadExecutor();
    private final LinearLayout rows;
    private AppCompatActivity activity;
    private TextManager messages;
    private Thread thread;

    public ScheduledMessagePanel(Context context, AttributeSet attrs) {
        super(context, attrs);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        addView(rows, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    void bind(AppCompatActivity activity, TextManager messages, Thread thread) {
        this.activity = activity;
        this.messages = messages;
        this.thread = thread;
        messages.scheduledMessages(thread).observe(activity, this::show);
    }

    @Override protected void onMeasure(int width, int height) {
        int available = MeasureSpec.getMode(height) == MeasureSpec.UNSPECIFIED
                ? getResources().getDisplayMetrics().heightPixels : MeasureSpec.getSize(height);
        int usefulHeight = Math.max(1, getResources().getDisplayMetrics().heightPixels / 4);
        super.onMeasure(width, MeasureSpec.makeMeasureSpec(Math.min(available, usefulHeight), MeasureSpec.AT_MOST));
    }

    void chooseTime(long defaultTime, LongConsumer selected) {
        Calendar time = Calendar.getInstance();
        time.setTimeInMillis(defaultTime);
        DatePickerDialog date = new DatePickerDialog(activity, (picker, year, month, day) -> {
            time.set(year, month, day);
            new TimePickerDialog(activity, (clock, hour, minute) -> {
                time.set(Calendar.HOUR_OF_DAY, hour);
                time.set(Calendar.MINUTE, minute);
                time.set(Calendar.SECOND, 0);
                time.set(Calendar.MILLISECOND, 0);
                if (time.getTimeInMillis() <= System.currentTimeMillis()) {
                    announce(R.string.scheduled_message_future_time);
                    return;
                }
                selected.accept(time.getTimeInMillis());
            }, time.get(Calendar.HOUR_OF_DAY), time.get(Calendar.MINUTE), DateFormat.is24HourFormat(activity)).show();
        }, time.get(Calendar.YEAR), time.get(Calendar.MONTH), time.get(Calendar.DAY_OF_MONTH));
        date.getDatePicker().setMinDate(System.currentTimeMillis());
        date.show();
    }

    void schedule(String body, List<Attachment> attachments, int subscription, long time,
            Consumer<Boolean> finished) {
        update(() -> {
            messages.scheduleMessage(thread, body, attachments, subscription, time);
            return true;
        }, finished);
    }

    private void show(List<ScheduledMessage> scheduled) {
        rows.removeAllViews();
        setVisibility(scheduled.isEmpty() ? GONE : VISIBLE);
        for (ScheduledMessage message : scheduled) {
            View row = LayoutInflater.from(getContext()).inflate(R.layout.scheduled_message_row, rows, false);
            TextView when = row.findViewById(R.id.scheduled_message_time);
            if (message.sending) {
                when.setText(R.string.message_pending);
                row.findViewById(R.id.scheduled_message_actions).setVisibility(GONE);
            } else if (message.failed) {
                when.setText(R.string.scheduled_message_failed);
            } else {
                int fields = DateUtils.FORMAT_SHOW_TIME;
                if (!DateUtils.isToday(message.sendAt)) fields |= DateUtils.FORMAT_SHOW_DATE;
                String time = DateUtils.formatDateTime(getContext(), message.sendAt, fields);
                when.setText(getResources().getString(messages.canScheduleExactMessages()
                        ? R.string.scheduled_message_at : R.string.scheduled_message_around, time));
            }
            TextView body = row.findViewById(R.id.scheduled_message_body);
            String summary = message.body;
            if (message.attachmentCount > 0) {
                String attachments = getResources().getQuantityString(R.plurals.scheduled_message_attachments,
                        message.attachmentCount, message.attachmentCount);
                summary = TextUtils.isEmpty(summary) ? attachments : summary + "\n" + attachments;
            }
            body.setText(summary);
            row.findViewById(R.id.scheduled_message_edit).setOnClickListener(view -> edit(message));
            row.findViewById(R.id.scheduled_message_send_now).setOnClickListener(view ->
                    update(() -> messages.rescheduleMessage(message.id, null, System.currentTimeMillis()), null));
            row.findViewById(R.id.scheduled_message_delete).setOnClickListener(view ->
                    update(() -> messages.cancelScheduledMessage(message.id), null));
            rows.addView(row);
        }
    }

    private void edit(ScheduledMessage message) {
        EditText body = new EditText(activity);
        body.setText(message.body);
        body.setSelection(body.length());
        body.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        body.setHint(R.string.compose_msg_hint_long);
        LinearLayout editor = new LinearLayout(activity);
        int margin = (int) (24 * getResources().getDisplayMetrics().density);
        editor.setPadding(margin, 0, margin, 0);
        editor.addView(body, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.scheduled_message_edit)
                .setView(editor)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.scheduled_message_pick_time, (dialog, which) -> {
                    String updated = body.getText().toString();
                    if (TextUtils.getTrimmedLength(updated) == 0 && message.attachmentCount == 0) {
                        announce(R.string.scheduled_message_empty);
                        return;
                    }
                    chooseTime(Math.max(message.sendAt, System.currentTimeMillis() + 60_000),
                            time -> update(() -> messages.rescheduleMessage(message.id, updated, time), null));
                })
                .show();
    }

    private void update(Edit action, Consumer<Boolean> finished) {
        EDITS.execute(() -> {
            boolean success;
            try {
                success = action.apply();
            } catch (RuntimeException | IOException failure) {
                success = false;
            }
            boolean applied = success;
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed() || activity.isFinishing()) return;
                if (!applied) announce(R.string.scheduled_message_change_failed);
                if (finished != null) finished.accept(applied);
            });
        });
    }

    private void announce(int message) {
        View composer = activity.findViewById(R.id.text_composer);
        Snackbar.make(composer, message, Snackbar.LENGTH_SHORT).setAnchorView(composer).show();
    }

    @FunctionalInterface
    private interface Edit {
        boolean apply() throws IOException;
    }
}
