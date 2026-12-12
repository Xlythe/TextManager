package com.xlythe.sms;

import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;

import com.bumptech.glide.Glide;
import com.xlythe.sms.adapter.ContactIconAdapter;
import com.xlythe.sms.adapter.ShareMediaAdapter;
import com.xlythe.sms.util.InteractionHaptics;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.util.MessageUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

import androidx.annotation.Nullable;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import static com.xlythe.sms.ContactSearchActivity.EXTRA_CONTACTS;
import static com.xlythe.sms.util.PermissionUtils.hasPermissions;

public class ShareMediaActivity extends ThemedMessagingActivity {
    private static final int REQUEST_CODE_CONTACT = 10001;

    private TextManager mManager;
    private SendSimPicker mSendSim;
    private RecyclerView mRecyclerView;
    private RecyclerView mIconRecyclerView;
    private ShareMediaAdapter mAdapter;
    private ContactIconAdapter mContactAdapter;
    private ImageView mImageView;
    private EditText mEditText;
    private ImageView mSend;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_share_media);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        // The app bar pads itself for the status bar; the rows below keep clear of the other bars, and
        // the send button of the navigation bar.
        SystemBars.pad(toolbar, false);
        SystemBars.pad(findViewById(R.id.share_header), false);
        SystemBars.pad(findViewById(R.id.list), false);
        SystemBars.padForIme(findViewById(R.id.send_bar));

        mManager = TextManager.getInstance(getBaseContext());

        if (!mManager.isDefaultSmsPackage() || !hasPermissions(this, MainActivity.REQUIRED_PERMISSIONS)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }

        mSendSim = new SendSimPicker(this, savedInstanceState);
        mRecyclerView = findViewById(R.id.list);
        mIconRecyclerView = findViewById(R.id.icon_list);
        mImageView = findViewById(R.id.media);
        mEditText = findViewById(R.id.message);
        mSend = findViewById(R.id.send);

        mRecyclerView.setHasFixedSize(true);
        mRecyclerView.setLayoutManager(new LinearLayoutManager(this));
        mAdapter = new ShareMediaAdapter(this, mManager.getThreadCursor());
        mAdapter.setOnClickListener(contacts -> {
            // Toggles the original adapters data so everything is in sync
            mAdapter.toggleSelection(contacts);
            mContactAdapter.updateData(mAdapter.getSelectedItems());
        });
        mRecyclerView.setAdapter(mAdapter);

        mIconRecyclerView.setHasFixedSize(true);
        //TODO: maybe change to true for RTL
        mIconRecyclerView.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        mContactAdapter = new ContactIconAdapter(this, mAdapter.getSelectedItems());
        mContactAdapter.setOnClickListener(contacts -> {
            // Toggles the original adapters data so everything is in sync
            mAdapter.toggleSelection(contacts);
            mContactAdapter.updateData(mAdapter.getSelectedItems());
        });
        mIconRecyclerView.setAdapter(mContactAdapter);

        final Attachment attachment = MessageUtils.getAttachment(this, getIntent());
        final String incoming = MessageUtils.getBody(getIntent());

        if (incoming != null) {
            mEditText.setText(incoming);
        }

        if (attachment == null) {
            mImageView.setVisibility(View.GONE);
        } else {
            Glide.with(getBaseContext())
                    .load(attachment.getUri())
                    .into(mImageView);
        }

        mSend.setOnClickListener(v -> {
            if (!mManager.isDefaultSmsPackage()) return;
            if (mAdapter.getSelectedItemCount() == 0) {
                finish();
                return;
            }
            mSendSim.send(v, subscriptionId -> send(attachment, subscriptionId));
        });
    }

    private void send(@Nullable Attachment attachment, int subscriptionId) {
        if (!mManager.isDefaultSmsPackage()) return;
        String message = mEditText.getText().toString();
        for (Set<Contact> contacts: mAdapter.getSelectedItems()) {
            TextManager.Builder builder = attachment == null ? mManager.send(message)
                    : message.isEmpty() ? mManager.send(attachment) : mManager.send(message, attachment);
            builder.usingSubscription(subscriptionId).to(contacts);
        }
        InteractionHaptics.confirm(mSend);
        startActivity(new Intent(getBaseContext(), MainActivity.class));
        finish();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent intent) {
        if (requestCode == REQUEST_CODE_CONTACT) {
            ArrayList<Contact> contacts = intent == null ? null : intent.getParcelableArrayListExtra(EXTRA_CONTACTS);
            if (resultCode == RESULT_OK && contacts != null) {
                // Yay! We got contacts back! Lets add them to our EditText
                for (Contact contact : contacts) {
                    Set<Contact> set = new HashSet<>();
                    set.add(contact);
                    mAdapter.toggleSelection(set);
                    mContactAdapter.updateData(mAdapter.getSelectedItems());
                }
            }
        } else {
            super.onActivityResult(requestCode, resultCode, intent);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_share_media, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        if (mSendSim != null) mSendSim.prepareMenu(menu.findItem(R.id.action_message_sim));
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (mSendSim != null) mSendSim.saveState(state);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == R.id.action_message_sim && mSendSim != null) {
            mSendSim.pickPreference();
            return true;
        } else if (id == R.id.action_search) {
            startContactSearch();
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    private void startContactSearch() {
        Intent intent = new Intent(getApplicationContext(), ContactSearchActivity.class);
        startActivityForResult(intent, REQUEST_CODE_CONTACT);
    }
}
