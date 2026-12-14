package com.xlythe.sms;

import android.Manifest;
import android.app.Application;
import android.content.Intent;
import android.content.OperationApplicationException;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.RemoteException;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.text.InputType;
import android.util.Log;
import android.util.Patterns;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.appcompat.widget.PopupMenu;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputLayout;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import com.xlythe.sms.drawable.ProfileDrawable;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.textmanager.text.Contact;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class ContactEditorActivity extends ThemedMessagingActivity {
    private static final String SOURCE = "source";
    private static final String GIVEN = "given";
    private static final String FAMILY = "family";
    private static final String ADDRESSES = "addresses";
    private static final String ADDRESS_ID = "id";
    private static final String EMAIL = "email";
    private static final String VALUE = "value";
    private static final int NAME_INPUT = InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_VARIATION_PERSON_NAME | InputType.TYPE_TEXT_FLAG_CAP_WORDS;

    private final List<AddressInput> addresses = new ArrayList<>();
    private final List<MaterialButton> addButtons = new ArrayList<>();
    private final ActivityResultLauncher<String> writePermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) requestSave();
                else showStatus(R.string.contact_editor_permission);
            });
    private EditorModel model;
    private MenuItem save;
    private LinearLayout form;
    private MaterialButton account;
    private TextView accountLabel;
    private TextView status;
    private EditText first;
    private EditText last;
    private ContactEditor.Source source;
    private Bundle restored;
    private boolean saving;

    @Override
    protected long conversationIn(Intent intent) {
        return intent.getLongExtra(ContactEditor.CONVERSATION, -1);
    }

    @Override
    protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        restored = state;
        setContentView(R.layout.activity_contact_editor);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        setTitle(getIntent().getData() == null ? R.string.info_add_contact : R.string.info_edit_contact);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        SystemBars.pad(toolbar, false);
        SystemBars.padForIme(findViewById(R.id.contact_editor_scroll));

        Contact participant = getIntent().getParcelableExtra(ContactEditor.PARTICIPANT);
        ImageView avatar = findViewById(R.id.contact_editor_avatar);
        if (participant != null) avatar.setImageDrawable(new ProfileDrawable(this, participant));
        else avatar.setVisibility(View.GONE);
        account = findViewById(R.id.contact_editor_account);
        accountLabel = findViewById(R.id.contact_editor_account_label);
        status = findViewById(R.id.contact_editor_status);
        form = findViewById(R.id.contact_editor_form);
        showStatus(R.string.contact_editor_loading);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (!saving) confirmDiscard(ContactEditorActivity.this::finish);
            }
        });

        model = new ViewModelProvider(this).get(EditorModel.class);
        model.sources.observe(this, this::showSources);
        model.result.observe(this, this::showSaveResult);
        model.load(getIntent().getData(), getIntent().getStringExtra(ContactEditor.ADDRESS));
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        save = menu.add(R.string.contact_editor_save).setEnabled(source != null && !saving);
        save.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        save.setOnMenuItemClickListener(item -> {
            requestSave();
            return true;
        });
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showSources(List<ContactEditor.Source> sources) {
        if (sources.isEmpty()) {
            showStatus(R.string.contact_editor_unavailable);
            return;
        }
        ContactEditor.Source selected = sources.get(0);
        if (restored != null) {
            long id = restored.getLong(SOURCE, selected.id);
            for (ContactEditor.Source option : sources) {
                if (option.id == id) selected = option;
            }
        }
        bindSource(selected);
        if (sources.size() > 1) {
            account.setVisibility(View.VISIBLE);
            accountLabel.setVisibility(View.GONE);
            account.setOnClickListener(view -> {
                PopupMenu popup = new PopupMenu(this, account);
                for (ContactEditor.Source option : sources) {
                    MenuItem item = popup.getMenu().add(accountName(option));
                    item.setOnMenuItemClickListener(ignored -> {
                        if (source != option) confirmDiscard(() -> bindSource(option));
                        return true;
                    });
                }
                popup.show();
            });
        } else {
            accountLabel.setVisibility(View.VISIBLE);
        }
    }

    private void bindSource(ContactEditor.Source selected) {
        source = selected;
        addresses.clear();
        addButtons.clear();
        form.removeAllViews();
        String destination = getString(R.string.contact_editor_account, accountName(source));
        account.setText(destination);
        accountLabel.setText(destination);
        ContactEditor.Name name = source.name;
        boolean restore = restored != null && restored.containsKey(SOURCE) && restored.getLong(SOURCE) == source.id;
        String given = name == null ? "" : name.given;
        String family = name == null ? "" : name.family;
        first = field(form, getString(R.string.contact_editor_first), NAME_INPUT,
                restore ? restored.getString(GIVEN, given) : given).getEditText();
        last = field(form, getString(R.string.contact_editor_last), NAME_INPUT,
                restore ? restored.getString(FAMILY, family) : family).getEditText();
        List<ContactEditor.Field> fields = restore ? restoreAddresses(restored) : source.fields;
        for (boolean email : new boolean[]{false, true}) {
            LinearLayout group = new LinearLayout(this);
            group.setOrientation(LinearLayout.VERTICAL);
            form.addView(group, new LinearLayout.LayoutParams(-1, -2));
            for (ContactEditor.Field address : fields) {
                if (address.email == email) addAddress(group, address);
            }
            MaterialButton add = (MaterialButton) getLayoutInflater().inflate(R.layout.contact_editor_add, form, false);
            add.setText(email ? R.string.contact_editor_add_email : R.string.contact_editor_add_phone);
            add.setOnClickListener(view -> {
                EditText input = addAddress(group, ContactEditor.Field.newAddress(email, ""));
                input.requestFocus();
                input.post(() -> WindowCompat.getInsetsController(getWindow(), input).show(WindowInsetsCompat.Type.ime()));
            });
            form.addView(add);
            addButtons.add(add);
        }
        restored = null;
        setSaving(saving);
        showStatus(0);
        findViewById(R.id.contact_editor_column).requestFocus();
    }

    private List<ContactEditor.Field> restoreAddresses(Bundle state) {
        ArrayList<Bundle> rows = state.getParcelableArrayList(ADDRESSES);
        if (rows == null) return source.fields;
        List<ContactEditor.Field> fields = new ArrayList<>();
        for (Bundle row : rows) {
            long id = row.getLong(ADDRESS_ID);
            String value = row.getString(VALUE, "");
            if (id < 0) {
                fields.add(ContactEditor.Field.newAddress(row.getBoolean(EMAIL), value));
            } else {
                for (ContactEditor.Field original : source.fields) {
                    if (original.id == id) fields.add(original.withValue(value));
                }
            }
        }
        return fields;
    }

    private TextInputLayout field(LinearLayout parent, CharSequence hint, int inputType, String value) {
        TextInputLayout layout = (TextInputLayout) getLayoutInflater().inflate(R.layout.contact_editor_field, parent, false);
        layout.setHint(hint);
        EditText input = layout.getEditText();
        input.setInputType(inputType);
        input.setText(value);
        parent.addView(layout);
        return layout;
    }

    private EditText addAddress(LinearLayout group, ContactEditor.Field address) {
        CharSequence hint = getString(address.email ? R.string.contact_editor_email : R.string.contact_editor_phone);
        if (address.id >= 0) {
            CharSequence type = address.email ? Email.getTypeLabel(getResources(), address.kind, address.label)
                    : Phone.getTypeLabel(getResources(), address.kind, address.label);
            hint = getString(address.email ? R.string.contact_editor_email_type : R.string.contact_editor_phone_type, type);
        }
        TextInputLayout layout = field(group, hint, address.email ? InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS : InputType.TYPE_CLASS_PHONE, address.value);
        layout.setEnabled(!address.readOnly && !saving);
        addresses.add(new AddressInput(address, layout));
        return layout.getEditText();
    }

    private String accountName(ContactEditor.Source option) {
        return option.account == null ? getString(R.string.contact_editor_device) : option.account;
    }

    private void requestSave() {
        if (source == null || saving) return;
        String given = value(first);
        String family = value(last);
        List<ContactEditor.Field> fields = new ArrayList<>();
        boolean hasAddress = false;
        for (AddressInput row : addresses) {
            String value = value(row.layout.getEditText());
            row.layout.setError(null);
            if (row.field.email && !value.isEmpty() && !value.equals(row.field.originalValue)
                    && !Patterns.EMAIL_ADDRESS.matcher(value).matches()) {
                row.layout.setError(getString(R.string.contact_editor_invalid_email));
                row.layout.getEditText().requestFocus();
                return;
            }
            fields.add(row.field.withValue(value));
            hasAddress |= !value.isEmpty();
        }
        if (source.id < 0 && given.isEmpty() && family.isEmpty() && !hasAddress) {
            showStatus(R.string.contact_editor_missing);
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            writePermission.launch(Manifest.permission.WRITE_CONTACTS);
            return;
        }
        model.save(source, given, family, fields);
    }

    private void showSaveResult(int result) {
        setSaving(result == EditorModel.SAVING);
        if (result == EditorModel.SAVING) {
            showStatus(R.string.contact_editor_saving);
        } else if (result == EditorModel.SAVED) {
            setResult(RESULT_OK);
            finish();
        } else if (result == EditorModel.FAILED) {
            showStatus(R.string.contact_editor_save_failed);
        }
    }

    private void setSaving(boolean busy) {
        saving = busy;
        if (save != null) save.setEnabled(source != null && !busy);
        account.setEnabled(!busy);
        if (source == null) return;
        first.setEnabled(!busy && (source.name == null || !source.name.readOnly));
        last.setEnabled(first.isEnabled());
        for (MaterialButton button : addButtons) button.setEnabled(!busy);
        for (AddressInput row : addresses) row.layout.setEnabled(!busy && !row.field.readOnly);
    }

    private void showStatus(int message) {
        status.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) status.setText(message);
    }

    private void confirmDiscard(Runnable action) {
        if (!edited()) {
            action.run();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.contact_editor_discard_title)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.contact_editor_discard, (dialog, which) -> action.run())
                .show();
    }

    private boolean edited() {
        if (source == null) return false;
        if (!value(first).equals(source.name == null ? "" : source.name.given)
                || !value(last).equals(source.name == null ? "" : source.name.family)) return true;
        for (AddressInput row : addresses) {
            if (!value(row.layout.getEditText()).equals(row.field.originalValue)) return true;
        }
        return false;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        if (source == null) {
            if (restored != null) out.putAll(restored);
            return;
        }
        out.putLong(SOURCE, source.id);
        out.putString(GIVEN, first.getText().toString());
        out.putString(FAMILY, last.getText().toString());
        ArrayList<Bundle> rows = new ArrayList<>();
        for (AddressInput row : addresses) {
            Bundle saved = new Bundle();
            saved.putLong(ADDRESS_ID, row.field.id);
            saved.putBoolean(EMAIL, row.field.email);
            saved.putString(VALUE, row.layout.getEditText().getText().toString());
            rows.add(saved);
        }
        out.putParcelableArrayList(ADDRESSES, rows);
    }

    private static String value(EditText input) {
        return input.getText().toString().trim();
    }

    private static final class AddressInput {
        final ContactEditor.Field field;
        final TextInputLayout layout;

        AddressInput(ContactEditor.Field field, TextInputLayout layout) {
            this.field = field;
            this.layout = layout;
        }
    }

    public static final class EditorModel extends AndroidViewModel {
        private static final Executor CONTACTS = Executors.newSingleThreadExecutor();
        private static final int SAVING = 1;
        private static final int SAVED = 2;
        private static final int FAILED = 3;
        final MutableLiveData<List<ContactEditor.Source>> sources = new MutableLiveData<>();
        final MutableLiveData<Integer> result = new MutableLiveData<>();
        private boolean loaded;

        public EditorModel(@NonNull Application application) {
            super(application);
        }

        void load(@Nullable Uri lookup, @Nullable String address) {
            if (loaded) return;
            loaded = true;
            CONTACTS.execute(() -> {
                try {
                    sources.postValue(ContactEditor.load(getApplication().getContentResolver(), lookup, address));
                } catch (RuntimeException unavailable) {
                    Log.w("ContactEditor", "Unable to read contact", unavailable);
                    sources.postValue(Collections.emptyList());
                }
            });
        }

        void save(ContactEditor.Source source, String given, String family, List<ContactEditor.Field> fields) {
            result.setValue(SAVING);
            CONTACTS.execute(() -> {
                try {
                    ContactEditor.save(getApplication().getContentResolver(), source, given, family, fields);
                    result.postValue(SAVED);
                } catch (RemoteException | OperationApplicationException | RuntimeException failure) {
                    Log.w("ContactEditor", "Unable to save contact", failure);
                    result.postValue(FAILED);
                }
            });
        }
    }
}
