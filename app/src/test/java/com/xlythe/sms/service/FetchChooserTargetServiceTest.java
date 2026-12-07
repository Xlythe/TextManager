package com.xlythe.sms.service;

import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.content.IntentFilter;

import com.xlythe.sms.MessageActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class FetchChooserTargetServiceTest {
    // Names the share target's component.
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void onlyTheDefaultSmsAppOffersShareTargets() {
        FetchChooserTargetService service = Robolectric.setupService(FetchChooserTargetService.class);

        assertTrue(service.onGetChooserTargets(new ComponentName(context, MessageActivity.class), new IntentFilter())
                .isEmpty());
    }
}
