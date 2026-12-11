package com.xlythe.sms;

import android.os.Bundle;

import androidx.appcompat.widget.Toolbar;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import com.xlythe.sms.codes.CodeCleanupJob;
import com.xlythe.sms.util.SystemBars;

public final class SettingsActivity extends ThemedMessagingActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(R.string.settings);
        setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());
        SystemBars.pad(toolbar, false);
        SystemBars.pad(findViewById(R.id.settings_content), true);
        MaterialSwitch autoDelete = findViewById(R.id.delete_verification_codes);
        autoDelete.setChecked(CodeCleanupJob.isEnabled(this));
        autoDelete.setOnCheckedChangeListener((button, checked) -> {
            if (CodeCleanupJob.setEnabled(this, checked)) return;
            button.setChecked(false);
            Snackbar.make(button, R.string.verification_code_auto_delete_unavailable, Snackbar.LENGTH_LONG).show();
        });
    }
}
