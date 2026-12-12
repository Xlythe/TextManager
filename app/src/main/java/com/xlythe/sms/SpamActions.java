package com.xlythe.sms;

import android.app.Activity;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.xlythe.manager.notifications.messages.MessageBasedNotificationManager;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Conversation actions and the Settings entry for shared blocked numbers. */
final class SpamActions {
    private static final Executor CHANGES = Executors.newSingleThreadExecutor();

    private SpamActions() {}

    static void show(Activity activity, TextManager manager, InboxOrganization organization, Thread thread, Runnable changed) {
        if (organization.isSpam(thread)) {
            report(activity, organization, thread, false, changed);
            return;
        }
        CHANGES.execute(() -> {
            String recipient = null;
            boolean canBlock = false;
            boolean blocked = false;
            try {
                recipient = singleRecipient(manager, thread.getLatestMessage());
                canBlock = recipient != null && BlockedSenders.available(activity);
                if (canBlock) blocked = BlockedSenders.isBlocked(activity, recipient);
            } catch (RuntimeException unavailable) {
                canBlock = false;
            }
            String address = recipient;
            boolean offerBlock = canBlock;
            boolean currentlyBlocked = blocked;
            activity.runOnUiThread(() -> {
                if (!open(activity)) return;
                if (!offerBlock) {
                    confirmReport(activity, organization, thread, changed);
                    return;
                }
                List<Integer> choices = new ArrayList<>();
                choices.add(currentlyBlocked ? R.string.block_number_unblock : R.string.block_number);
                choices.add(R.string.spam_report);
                if (!currentlyBlocked) choices.add(R.string.spam_block_and_report);
                String[] labels = new String[choices.size()];
                for (int i = 0; i < labels.length; i++) labels[i] = activity.getString(choices.get(i));
                new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.spam_actions)
                        .setItems(labels, (dialog, index) -> {
                            int action = choices.get(index);
                            if (action == R.string.spam_report) confirmReport(activity, organization, thread, changed);
                            else if (action == R.string.block_number_unblock) confirmUnblock(activity, address, changed);
                            else confirmBlock(activity, organization, thread, address,
                                    action == R.string.spam_block_and_report, changed);
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        });
    }

    @Nullable private static String singleRecipient(TextManager manager, @Nullable Text latest) {
        if (latest == null) return null;
        Set<Contact> recipients = manager.getMembersExceptMe(latest).get();
        if (recipients.size() != 1) return null;
        String number = recipients.iterator().next().getNumber();
        return TextUtils.isEmpty(number) ? null : number;
    }

    private static void confirmReport(Activity activity, InboxOrganization organization, Thread thread, Runnable changed) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.spam_report)
                .setMessage(R.string.spam_report_summary)
                .setPositiveButton(R.string.spam_report, (dialog, which) ->
                        report(activity, organization, thread, true, changed))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void confirmBlock(Activity activity, InboxOrganization organization, Thread thread, String address,
            boolean report, Runnable changed) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.block_number_title, address))
                .setMessage(report ? R.string.spam_block_and_report_summary : R.string.block_number_summary)
                .setPositiveButton(report ? R.string.spam_block_and_report : R.string.block_number,
                        (dialog, which) -> CHANGES.execute(() -> {
                            if (!apply(() -> BlockedSenders.block(activity, address))) {
                                finish(activity, R.string.block_number_failed, null);
                                return;
                            }
                            if (report && !apply(() -> markSpam(activity, organization, thread, true))) {
                                finish(activity, R.string.spam_partially_applied, changed);
                                return;
                            }
                            finish(activity, report ? R.string.spam_moved : R.string.block_number_done, changed);
                        }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void report(Activity activity, InboxOrganization organization, Thread thread,
            boolean spam, Runnable changed) {
        CHANGES.execute(() -> {
            boolean saved = apply(() -> markSpam(activity, organization, thread, spam));
            int result = !saved ? R.string.spam_change_failed : spam ? R.string.spam_moved : R.string.spam_restored;
            finish(activity, result, saved ? changed : null);
        });
    }

    private static boolean markSpam(Activity activity, InboxOrganization organization, Thread thread, boolean spam) {
        if (!organization.setSpam(thread, spam)) return false;
        if (spam) MessageBasedNotificationManager.from(activity).cancelThread(thread.getId());
        return true;
    }

    static void showBlockedNumbers(Activity activity) {
        CHANGES.execute(() -> {
            List<String> blocked;
            try {
                blocked = BlockedSenders.list(activity);
            } catch (RuntimeException unavailable) {
                finish(activity, R.string.blocked_numbers_unavailable, null);
                return;
            }
            activity.runOnUiThread(() -> {
                if (!open(activity)) return;
                MaterialAlertDialogBuilder list = new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.blocked_numbers)
                        .setPositiveButton(android.R.string.ok, null);
                if (blocked.isEmpty()) list.setMessage(R.string.blocked_numbers_empty);
                else list.setItems(blocked.toArray(new String[0]), (dialog, index) ->
                        confirmUnblock(activity, blocked.get(index), () -> showBlockedNumbers(activity)));
                list.show();
            });
        });
    }

    private static void confirmUnblock(Activity activity, String address, Runnable changed) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.unblock_number_title, address))
                .setMessage(R.string.unblock_number_summary)
                .setPositiveButton(R.string.block_number_unblock, (dialog, which) -> CHANGES.execute(() -> {
                    boolean saved = apply(() -> BlockedSenders.unblock(activity, address));
                    finish(activity, saved ? R.string.unblock_number_done : R.string.unblock_number_failed,
                            saved ? changed : null);
                }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static boolean apply(java.util.function.BooleanSupplier operation) {
        try {
            return operation.getAsBoolean();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static void finish(Activity activity, int feedback, @Nullable Runnable changed) {
        activity.runOnUiThread(() -> {
            if (!open(activity)) return;
            Toast.makeText(activity, feedback, Toast.LENGTH_SHORT).show();
            if (changed != null) changed.run();
        });
    }

    private static boolean open(Activity activity) {
        return !activity.isFinishing() && !activity.isDestroyed();
    }
}
