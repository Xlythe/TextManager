package com.xlythe.sms.view;

import android.app.Dialog;
import android.content.Context;
import android.telephony.PhoneNumberUtils;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.xlythe.sms.R;
import com.xlythe.sms.adapter.MessageAdapter;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Status;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * The details of one message, from its long-press card: what kind it is, who it's from or to, when
 * it came or went, and for one we sent, whether it got there.
 */
public final class MessageDetails {
    private MessageDetails() {}

    /** Shows the message's details in a dialog. */
    @MainThread
    @NonNull
    public static Dialog show(@NonNull Context context, @NonNull TextManager manager, @NonNull Text text) {
        View view = LayoutInflater.from(context).inflate(R.layout.message_details, null);
        ViewGroup rows = view.findViewById(R.id.message_details);
        addRow(rows, R.id.message_details_type, R.string.message_details_type,
                context.getString(text.isMms() ? R.string.message_details_mms : R.string.message_details_sms));
        if (text.isIncoming()) {
            List<Contact> sender = new ArrayList<>();
            sender.add(manager.getSender(text).get());
            addRow(rows, R.id.message_details_people, R.string.message_details_from, people(context, sender));
            addRow(rows, R.id.message_details_time, R.string.message_details_received, time(context, text));
        } else {
            addRow(rows, R.id.message_details_people, R.string.message_details_to,
                    people(context, manager.getMembersExceptMe(text).get()));
            addRow(rows, R.id.message_details_time, R.string.message_details_sent, time(context, text));
            addRow(rows, R.id.message_details_status, R.string.message_details_status,
                    context.getString(status(text)));
        }
        return new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.message_details_title)
                .setView(view)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    /** Adds a row with its label over its value. The value can be selected, to copy a number. */
    private static void addRow(ViewGroup rows, int id, @StringRes int label, CharSequence value) {
        View row = LayoutInflater.from(rows.getContext()).inflate(R.layout.item_message_detail, rows, false);
        row.setId(id);
        ((TextView) row.findViewById(R.id.message_detail_label)).setText(label);
        ((TextView) row.findViewById(R.id.message_detail_value)).setText(value);
        rows.addView(row);
    }

    /** Each person on a line of their own, by name and number, or by number alone if unnamed. */
    private static String people(Context context, Collection<Contact> contacts) {
        List<String> lines = new ArrayList<>();
        for (Contact contact : contacts) {
            String number = number(contact);
            lines.add(contact.hasName() && !TextUtils.isEmpty(number)
                    ? context.getString(R.string.message_details_person, contact.getDisplayName(), number)
                    : contact.getDisplayName());
        }
        return TextUtils.join("\n", lines);
    }

    /** The contact's number, formatted as the user's country writes it where it can be. */
    private static String number(Contact contact) {
        String number = contact.getNumber();
        if (TextUtils.isEmpty(number) || !PhoneNumberUtils.isGlobalPhoneNumber(number)) {
            return number;
        }
        String formatted = PhoneNumberUtils.formatNumber(number, Locale.getDefault().getCountry());
        return TextUtils.isEmpty(formatted) ? number : formatted;
    }

    private static String time(Context context, Text text) {
        return DateUtils.formatDateTime(context, text.getTimestamp(), DateUtils.FORMAT_SHOW_DATE
                | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_SHOW_TIME);
    }

    /** Whether a message we sent got there, as far as the phone knows. */
    @VisibleForTesting
    @StringRes
    static int status(Text text) {
        if (MessageAdapter.hasFailed(text)) {
            return R.string.message_details_not_sent;
        }
        if (text.getStatus() == Status.PENDING) {
            return R.string.message_details_sending;
        }
        if (text.getStatus() == Status.COMPLETE) {
            return R.string.message_details_delivered;
        }
        return R.string.message_details_sent_status;
    }
}
