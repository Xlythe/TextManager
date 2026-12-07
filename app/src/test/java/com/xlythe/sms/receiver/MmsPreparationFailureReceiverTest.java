package com.xlythe.sms.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.content.Context;
import android.content.Intent;

import com.xlythe.sms.R;
import com.xlythe.textmanager.text.TextManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowToast;

@RunWith(RobolectricTestRunner.class)
public class MmsPreparationFailureReceiverTest {
    // Delivers the broadcast and supplies the message the toast should show.
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void failedPreparationTellsTheUser() {
        new MmsPreparationFailureReceiver().onReceive(context, new Intent(TextManager.ACTION_MMS_PREPARATION_FAILED));

        assertEquals(context.getString(R.string.mms_preparation_failed), ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void otherActionsAreIgnored() {
        new MmsPreparationFailureReceiver().onReceive(context, new Intent("unrelated"));

        assertNull(ShadowToast.getTextOfLatestToast());
    }
}
