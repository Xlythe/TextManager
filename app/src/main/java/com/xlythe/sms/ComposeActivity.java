package com.xlythe.sms;

import android.annotation.TargetApi;
import android.app.ActivityOptions;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Pair;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

import com.xlythe.sms.util.CompactWindow;
import com.xlythe.sms.util.InteractionHaptics;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.sms.view.ContactEditText;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.util.MessageUtils;

import java.util.ArrayList;

import androidx.annotation.Nullable;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;

import static com.xlythe.sms.ContactSearchActivity.EXTRA_CONTACTS;
import static com.xlythe.sms.ContactSearchActivity.EXTRA_CURSOR;
import static com.xlythe.sms.util.PermissionUtils.hasPermissions;

public class ComposeActivity extends ThemedMessagingActivity {
    private static final int REQUEST_CODE_CONTACT = 10001;

    private ContactEditText mContacts;
    private boolean mKeepsNewMessageDraft;
    private EditText mMessage;
    private TextManager mManager;
    private SendSimPicker mSendSim;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_compose);
        Toolbar toolbar = findViewById(R.id.toolbar);
        boolean coverSized = CompactWindow.isCoverSized(getResources().getConfiguration());
        if (coverSized) {
            toolbar.setMinimumHeight(getResources().getDimensionPixelSize(R.dimen.compact_toolbar_height));
        }
        setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        // The app bar pads itself for the status bar; the toolbar's sides and the fields keep clear of
        // the other bars.
        SystemBars.pad(toolbar, false);
        NestedScrollView fields = findViewById(R.id.compose_fields);
        SystemBars.padForIme(fields);

        mManager = TextManager.getInstance(getBaseContext());

        if (!mManager.isDefaultSmsPackage() || !hasPermissions(this, MainActivity.REQUIRED_PERMISSIONS)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }

        mSendSim = new SendSimPicker(this, savedInstanceState);
        mContacts = findViewById(R.id.contacts);
        mMessage = findViewById(R.id.message);
        Intent intent = getIntent();
        mKeepsNewMessageDraft = intent.getAction() == null && intent.getData() == null;
        if (coverSized) {
            int padding = getResources().getDimensionPixelSize(R.dimen.cover_content_padding);
            mMessage.setPaddingRelative(padding, padding / 2, padding, padding / 2);
            mMessage.setImeOptions(mMessage.getImeOptions() | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            int minimumHeight = mMessage.getMinHeight();
            fields.getViewTreeObserver().addOnGlobalLayoutListener(() -> fitCoverEditor(fields, minimumHeight));
        }

        // A tap on the field opens the search: the first tap focuses it, later ones click it. The
        // window also focuses the field itself while it is first laid out (before Android 9, or
        // without touch), and the search waits for the user, who acts only once the window has focus.
        mContacts.setOnClickListener(v -> startContactSearch());
        mContacts.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && v.hasWindowFocus()) {
                startContactSearch();
            }
        });

        if (savedInstanceState == null) {
            // New Message resumes its draft. An external launch uses its own recipients and text.
            String action = intent.getAction();
            if (mKeepsNewMessageDraft) {
                Drafts.NewMessage draft = Drafts.getNewMessage(this);
                mContacts.setText(draft.recipients);
                mContacts.setSelection(mContacts.length());
                mMessage.setText(draft.body);
                mMessage.setSelection(mMessage.length());
            } else if (Intent.ACTION_SEND.equals(action)
                    || Intent.ACTION_SENDTO.equals(action)
                    || Intent.ACTION_VIEW.equals(action)) {
                String[] recipients = MessageUtils.getRecipients(intent);
                String body = MessageUtils.getBody(intent);

                if (recipients != null) {
                    String address = TextUtils.join(";", recipients);
                    if (!TextUtils.isEmpty(address) && !address.endsWith(";")) {
                        address += ";";
                    }
                    mContacts.setText(address);
                    mContacts.setSelection(mContacts.getText().length());
                }
                mMessage.setText(body);
            }
        }
    }

    @Override
    protected void onPostCreate(@Nullable Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        if (!mKeepsNewMessageDraft) return;

        // Restore the window's state before listening for edits.
        TextWatcher keepDraft = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable text) {
                Drafts.putNewMessage(ComposeActivity.this, mContacts.getText().toString(),
                        mMessage.getText().toString());
            }
        };
        mContacts.addTextChangedListener(keepDraft);
        mMessage.addTextChangedListener(keepDraft);
    }

    private void fitCoverEditor(NestedScrollView fields, int minimumHeight) {
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(fields);
        boolean typing = mMessage.hasFocus() && insets != null
                && insets.isVisible(WindowInsetsCompat.Type.ime());
        int recipientVisibility = typing ? View.GONE : View.VISIBLE;
        if (mContacts.getVisibility() != recipientVisibility) {
            mContacts.setVisibility(recipientVisibility);
            mMessage.setMinHeight(typing ? 0 : minimumHeight);
            fields.scrollTo(0, 0);
        }
        // Bound the editor to the area above the IME so its own scrolling keeps the caret visible.
        int available = fields.getHeight() - fields.getPaddingTop() - fields.getPaddingBottom();
        int maximumHeight = typing ? Math.max(1, available) : Integer.MAX_VALUE;
        if (mMessage.getMaxHeight() != maximumHeight) {
            mMessage.setMaxHeight(maximumHeight);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mContacts == null) return;
        mContacts.setEnabled(mManager.isDefaultSmsPackage());
        mMessage.setEnabled(mManager.isDefaultSmsPackage());
    }

    private void scheduleStartPostponedTransition(final View sharedElement) {
        sharedElement.getViewTreeObserver().addOnPreDrawListener(
                new ViewTreeObserver.OnPreDrawListener() {
                    @TargetApi(21)
                    @Override
                    public boolean onPreDraw() {
                        sharedElement.getViewTreeObserver().removeOnPreDrawListener(this);
                        startPostponedEnterTransition();
                        return true;
                    }
                });
    }

    @TargetApi(21)
    @Override
    public void onActivityReenter(int resultCode, Intent intent) {
        super.onActivityReenter(resultCode, intent);
        intent.setExtrasClassLoader(getClassLoader());
        if (intent.hasExtra(EXTRA_CONTACTS)) {
            ArrayList<Contact> contacts = intent.getParcelableArrayListExtra(EXTRA_CONTACTS);
            mContacts.setContacts(contacts);
            int cursor = intent.getIntExtra(EXTRA_CURSOR, mContacts.getText().length());
            mContacts.setSelection(cursor);
        }
        postponeEnterTransition();
        scheduleStartPostponedTransition(mContacts);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent intent) {
        if (requestCode == REQUEST_CODE_CONTACT) {
            ArrayList<Contact> contacts = intent == null ? null : intent.getParcelableArrayListExtra(EXTRA_CONTACTS);
            if (resultCode == RESULT_OK && contacts != null) {
                // Yay! We got contacts back! Lets add them to our EditText
                mContacts.setContacts(contacts);
                int cursor = intent.getIntExtra(EXTRA_CURSOR, mContacts.getText().length());
                mContacts.setSelection(cursor);
            }
        } else {
            super.onActivityResult(requestCode, resultCode, intent);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_compose, menu);
        menu.findItem(R.id.action_send).setEnabled(mManager.isDefaultSmsPackage());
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
        }

        if (id == R.id.action_send) {
            if (mContacts == null || !mManager.isDefaultSmsPackage()) return true;
            ArrayList<Contact> recipients = mContacts.getContacts();
            String body = mMessage.getText().toString();
            if (!body.isEmpty() && !recipients.isEmpty()) {
                String addressDraft = mContacts.getText().toString();
                mSendSim.send(findViewById(R.id.action_send), subscriptionId -> {
                    if (!mManager.isDefaultSmsPackage()) return;
                    mManager.send(body).usingSubscription(subscriptionId).to(recipients);
                    if (mKeepsNewMessageDraft) {
                        Drafts.clearSentNewMessage(this, addressDraft, body);
                    }
                    InteractionHaptics.confirm(findViewById(R.id.toolbar));
                    finish();
                });
            }
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    private void startContactSearch() {
        Intent intent = new Intent(getApplicationContext(), ContactSearchActivity.class);
        intent.putParcelableArrayListExtra(EXTRA_CONTACTS, mContacts.getContacts());
        intent.putExtra(EXTRA_CURSOR, mContacts.getSelectionStart());
        // With animations disabled, the shared element can leave the search field hidden
        // as the older edge-to-edge window resizes for the keyboard.
        if (Settings.Global.getFloat(getContentResolver(), Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) > 0
                && Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0) {
            ActivityOptions options = ActivityOptions.makeSceneTransitionAnimation(this,
                    Pair.create(mContacts, "edit_text"));
            startActivityForResult(intent, REQUEST_CODE_CONTACT, options.toBundle());
        } else {
            startActivityForResult(intent, REQUEST_CODE_CONTACT);
        }
    }
}
