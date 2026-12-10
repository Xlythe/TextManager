package com.xlythe.sms;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;

import com.xlythe.sms.adapter.ContactAdapter;
import com.xlythe.sms.decoration.DividerItemDecoration;
import com.xlythe.sms.util.CompactWindow;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.sms.view.ContactEditText;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.TextManager;

import java.util.ArrayList;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

public class ContactSearchActivity extends ThemedMessagingActivity implements ContactAdapter.ClickListener {
    private static final String TAG = ContactSearchActivity.class.getSimpleName();

    public static final String EXTRA_CONTACTS = "contacts";
    public static final String EXTRA_CURSOR = "cursor";

    private TextManager mManager;

    private ContactEditText mInputField;
    private RecyclerView mRecyclerView;

    private ContactAdapter mAdapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_contact_search);
        setResult(RESULT_OK);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                setResult();
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
            }
        });

        mManager = TextManager.getInstance(getBaseContext());

        mInputField = findViewById(R.id.field);
        // From Android 15 the window reaches under the system bars: a space takes the status bar's
        // place, and the field and the list keep clear of the other bars.
        SystemBars.fill(findViewById(R.id.status_bar_space), Gravity.TOP);
        SystemBars.pad(mInputField, false);
        mInputField.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                setResult();
                finish();
                return true;
            }
            return false;
        });
        mInputField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                mAdapter.swapCursor(mManager.getContactCursor(mInputField.getPendingText()));
            }
        });

        mRecyclerView = findViewById(R.id.list);
        if (CompactWindow.isCoverSized(getResources().getConfiguration())) {
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            SystemBars.padForIme(mRecyclerView);
        } else {
            SystemBars.pad(mRecyclerView, true);
        }
        mRecyclerView.setHasFixedSize(true);
        mRecyclerView.setLayoutManager(new LinearLayoutManager(this));
        mAdapter = new ContactAdapter(this, mManager.getContactCursor(""));
        mRecyclerView.setAdapter(mAdapter);
        mRecyclerView.addItemDecoration(new DividerItemDecoration(this, DividerItemDecoration.VERTICAL_LIST));

        if (getIntent().hasExtra(EXTRA_CONTACTS)) {
            ArrayList<Contact> contacts = getIntent().getParcelableArrayListExtra(EXTRA_CONTACTS);
            mInputField.setContacts(contacts);
        }

        if (getIntent().hasExtra(EXTRA_CURSOR)) {
            mInputField.setSelection(Math.min(mInputField.getText().length(), getIntent().getIntExtra(EXTRA_CURSOR, mInputField.getText().length())));
        }
    }

    @Override
    public void onItemClicked(Contact contact) {
        mInputField.insert(contact);
    }

    private void setResult() {
        // Insert any remaining text
        mInputField.insertPendingText();

        // Send result
        Intent intent = new Intent();
        intent.putParcelableArrayListExtra(EXTRA_CONTACTS, mInputField.getContacts());
        intent.putExtra(EXTRA_CURSOR, mInputField.getSelectionStart());
        setResult(RESULT_OK, intent);
    }
}
