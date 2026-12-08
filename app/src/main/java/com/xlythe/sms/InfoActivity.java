package com.xlythe.sms;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.telephony.PhoneNumberUtils;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import com.xlythe.sms.adapter.MessageAttachmentAdapter;
import com.xlythe.sms.drawable.ProfileDrawable;
import com.xlythe.sms.util.PhoneTypes;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import androidx.annotation.MainThread;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.text.BidiFormatter;
import androidx.core.text.TextDirectionHeuristicsCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

public class InfoActivity extends AppCompatActivity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_info);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        getSupportActionBar().setDisplayHomeAsUpEnabled(true);

        final TextManager manager =  TextManager.getInstance(this);

        Thread thread = getIntent().getParcelableExtra(MessageActivity.EXTRA_THREAD);
        final Set<Contact> contacts = manager.getMembersExceptMe(thread.getLatestMessage()).get();

        final TextView name = findViewById(R.id.name);
        final ImageView icon = findViewById(R.id.icon);

        // A single saved contact is named once, large, above their row.
        boolean header = contacts.size() == 1 && contacts.iterator().next().hasName();
        if (header) {
            icon.setVisibility(View.VISIBLE);
            name.setVisibility(View.VISIBLE);
            icon.setImageDrawable(new ProfileDrawable(this, contacts));
            name.setText(contacts.iterator().next().getDisplayName());
        } else {
            icon.setVisibility(View.GONE);
            name.setVisibility(View.GONE);
        }

        // Only the default SMS app may read or change the blocked numbers.
        boolean blocking = Build.VERSION.SDK_INT >= 24 && manager.isDefaultSmsPackage();
        ViewGroup participants = findViewById(R.id.holder);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (Contact contact : contacts) {
            View row = inflater.inflate(R.layout.info_participant, participants, false);
            bindParticipant(row, contact, header, blocking ? manager : null);
            participants.addView(row);
        }

        RecyclerView recyclerView = findViewById(R.id.recycler_view);
        recyclerView.setLayoutManager(new GridLayoutManager(this, 2));
        recyclerView.setHasFixedSize(false);

        List<Attachment> attachments = manager.getAttachments(thread);
        Collections.reverse(attachments);

        MessageAttachmentAdapter adapter = new MessageAttachmentAdapter(this, attachments);
        recyclerView.setAdapter(adapter);

        adapter.setOnClickListener(attachment -> {
            Intent i = new Intent(getBaseContext(), MediaActivity.class);
            i.putExtra(MediaActivity.EXTRA_ATTACHMENT, attachment);
            startActivity(i);
        });
    }

    /**
     * Shows who one person in the conversation is and, with a manager that may block numbers, a
     * button that blocks or unblocks that person alone. Under the large name a single contact
     * already has, the row leads with the number instead.
     */
    @MainThread
    private void bindParticipant(View row, Contact contact, boolean named, @Nullable TextManager manager) {
        ImageView avatar = row.findViewById(R.id.participant_avatar);
        TextView title = row.findViewById(R.id.participant_name);
        TextView details = row.findViewById(R.id.participant_details);
        Button block = row.findViewById(R.id.participant_block);

        String number = number(contact);
        CharSequence type = PhoneTypes.of(this, contact.getNumber());
        avatar.setVisibility(named ? View.GONE : View.VISIBLE);
        avatar.setImageDrawable(named ? null : new ProfileDrawable(this, contact));
        CharSequence detail;
        if (contact.hasName() && !named) {
            title.setText(contact.getDisplayName());
            detail = type == null ? number : getString(R.string.info_number_type, number, type);
        } else {
            title.setText(number);
            detail = type;
        }
        details.setText(detail);
        details.setVisibility(TextUtils.isEmpty(detail) ? View.GONE : View.VISIBLE);

        if (manager == null) {
            block.setVisibility(View.GONE);
            return;
        }
        showBlocked(block, contact, manager.isBlocked(contact));
        block.setOnClickListener(v -> {
            if (v.isActivated()) {
                manager.unblock(contact);
            } else {
                manager.block(contact);
            }
            // Read back, so a change the system refused leaves the button as it was.
            showBlocked(block, contact, manager.isBlocked(contact));
        });
    }

    /** Makes the button offer the opposite of the person's blocked state. */
    @MainThread
    private void showBlocked(Button block, Contact contact, boolean blocked) {
        block.setActivated(blocked);
        block.setText(blocked ? R.string.info_unblock : R.string.info_block);
        block.setContentDescription(getString(blocked ? R.string.info_unblock_description : R.string.info_block_description,
                contact.getDisplayName()));
    }

    /** The contact's number formatted for the user's country, and kept left to right in any language. */
    private static String number(Contact contact) {
        String raw = contact.getNumber();
        if (TextUtils.isEmpty(raw)) {
            return contact.getDisplayName();
        }
        String formatted = PhoneNumberUtils.formatNumber(raw, Locale.getDefault().getCountry());
        return BidiFormatter.getInstance().unicodeWrap(TextUtils.isEmpty(formatted) ? raw : formatted,
                TextDirectionHeuristicsCompat.LTR);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == android.R.id.home) {
            finish();
            return true;
        }

        return super.onOptionsItemSelected(item);
    }
}
