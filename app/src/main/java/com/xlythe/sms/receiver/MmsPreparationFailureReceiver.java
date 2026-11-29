package com.xlythe.sms.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;
import com.xlythe.sms.R;
import com.xlythe.textmanager.text.TextManager;

public final class MmsPreparationFailureReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (TextManager.ACTION_MMS_PREPARATION_FAILED.equals(intent.getAction())) {
            Toast.makeText(context, R.string.mms_preparation_failed, Toast.LENGTH_LONG).show();
        }
    }
}
