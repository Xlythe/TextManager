package com.xlythe.sms;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.util.TypedValue;
import android.view.Gravity;

import com.xlythe.messaging.theme.MessagingTheme;
import com.xlythe.messaging.theme.MessagingThemePicker;
import com.xlythe.sms.util.ColorUtils;

import com.xlythe.sms.adapter.MessageAttachmentAdapter;
import com.xlythe.sms.drawable.ProfileDrawable;
import com.xlythe.sms.util.PhoneTypes;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.PhoneNumbers;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.MainThread;
import androidx.annotation.Nullable;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.text.BidiFormatter;
import androidx.core.text.TextDirectionHeuristicsCompat;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

public class InfoActivity extends ThemedMessagingActivity {
    private TextManager manager;
    private Thread thread;
    private boolean hadPhoneAccess;
    private final ActivityResultLauncher<String> readSims = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted || thread == null) return;
                showParticipants(manager.getMembersExceptMe(thread.getLatestMessage()).get());
                setResult(RESULT_OK);
            });
    private final ActivityResultLauncher<Intent> openContactEditor = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (thread == null || result.getResultCode() != RESULT_OK) return;
                showParticipants(ContactEditor.refreshParticipants(manager, thread.getLatestMessage()));
                setResult(RESULT_OK);
            });

    @Override
    protected long conversationIn(Intent intent) {
        Thread thread = intent.getParcelableExtra(MessageActivity.EXTRA_THREAD);
        return thread == null ? -1 : thread.getIdAsLong();
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_info);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        // The window reaches under the system bars and any display cutout. The app
        // bar pads itself for the status bar, the toolbar and each full-width row keep their content
        // clear of the sides, and the page scrolls clear of the bar below.
        SystemBars.pad(toolbar, false);
        padBottom(findViewById(R.id.info));
        padSides(findViewById(R.id.attachments_heading));

        manager = TextManager.getInstance(this);
        thread = getIntent().getParcelableExtra(MessageActivity.EXTRA_THREAD);
        if (thread == null) {
            finish();
            return;
        }
        long id = thread.getIdAsLong();
        useConversationTheme(id);
        TextView appearance = new TextView(this);
        appearance.setText(R.string.conversation_appearance);
        appearance.setTextSize(16);
        appearance.setGravity(Gravity.CENTER_VERTICAL);
        float density = getResources().getDisplayMetrics().density;
        appearance.setPaddingRelative((int) (20 * density), 0, (int) (20 * density), 0);
        appearance.setMinHeight((int) (56 * density));
        TypedValue ripple = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        appearance.setBackgroundResource(ripple.resourceId);
        appearance.setOnClickListener(view -> MessagingThemePicker.show(this, id, ColorUtils.presets(),
                ColorUtils.names(), messagingTheme() == null ? ColorUtils.preset(this, id) : -1,
                index -> ColorUtils.setPreset(this, id, index)));
        View attachmentsHeading = findViewById(R.id.attachments_heading);
        ViewGroup sections = (ViewGroup) attachmentsHeading.getParent();
        sections.addView(appearance, sections.indexOfChild(attachmentsHeading));
        padSides(appearance);

        View excludeSims = findViewById(R.id.info_exclude_sims);
        excludeSims.setOnClickListener(view -> readSims.launch(Manifest.permission.READ_PHONE_STATE));
        padSides(excludeSims);
        showParticipants(manager.getMembersExceptMe(thread.getLatestMessage()).get());

        RecyclerView recyclerView = findViewById(R.id.recycler_view);
        recyclerView.setLayoutManager(new GridLayoutManager(this, 2));
        recyclerView.setHasFixedSize(false);
        padSides(recyclerView);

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

    @Override
    protected void onResume() {
        super.onResume();
        if (thread != null && hadPhoneAccess != SendSimPicker.hasPhoneAccess(this)) {
            showParticipants(manager.getMembersExceptMe(thread.getLatestMessage()).get());
            setResult(RESULT_OK);
        }
    }

    private void showParticipants(Set<Contact> contacts) {
        hadPhoneAccess = SendSimPicker.hasPhoneAccess(this);
        boolean offer = contacts.size() > 1 && Build.VERSION.SDK_INT >= 26
                && !hadPhoneAccess && SendSimPicker.hasMultipleModems(this);
        findViewById(R.id.info_exclude_sims).setVisibility(offer ? View.VISIBLE : View.GONE);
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
        participants.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (Contact contact : contacts) {
            View row = inflater.inflate(R.layout.info_participant, participants, false);
            bindParticipant(row, contact, header, blocking ? manager : null);
            padSides(row);
            participants.addView(row);
        }
        ViewCompat.requestApplyInsets(participants);
    }

    /**
     * Adds the bars and any display cutout at the view's sides to the start and end padding it has
     * now. A full-width row keeps its background at the window's edges and its content clear of them.
     * The padding is relative, so a start that the layout pads more than the end stays at the start
     * in a right-to-left language.
     */
    @MainThread
    private static void padSides(View view) {
        int start = view.getPaddingStart();
        int end = view.getPaddingEnd();
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = SystemBars.of(insets);
            boolean rtl = v.getResources().getConfiguration().getLayoutDirection()
                    == View.LAYOUT_DIRECTION_RTL;
            v.setPaddingRelative(start + (rtl ? bars.right : bars.left), v.getPaddingTop(),
                    end + (rtl ? bars.left : bars.right), v.getPaddingBottom());
            return insets;
        });
    }

    /** Lets the page scroll its end above the bar along the bottom of the window. */
    @MainThread
    private static void padBottom(ViewGroup page) {
        int below = page.getPaddingBottom();
        page.setClipToPadding(false);
        ViewCompat.setOnApplyWindowInsetsListener(page, (v, insets) -> {
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(),
                    below + SystemBars.of(insets).bottom);
            return insets;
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
        Button edit = row.findViewById(R.id.participant_edit);
        Button block = row.findViewById(R.id.participant_block);

        String number = number(this, contact);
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

        Intent editor = ContactEditor.intentFor(this, contact, thread.getIdAsLong());
        if (editor == null) {
            edit.setVisibility(View.GONE);
        } else {
            boolean saved = editor.getData() != null;
            edit.setText(saved ? R.string.info_edit_contact : R.string.info_add_contact);
            edit.setContentDescription(getString(saved ? R.string.info_edit_contact_description
                    : R.string.info_add_contact_description, contact.getDisplayName()));
            edit.setOnClickListener(v -> openContactEditor.launch(editor));
        }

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

    /** The contact's number formatted for the SMS SIM's region, and kept left to right in any language. */
    static String number(Context context, Contact contact) {
        String raw = contact.getNumber();
        if (TextUtils.isEmpty(raw)) {
            return contact.getDisplayName();
        }
        String formatted = contact.hasName() ? PhoneNumbers.format(context, raw) : contact.getDisplayName();
        return BidiFormatter.getInstance().unicodeWrap(formatted,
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
