package com.xlythe.sms.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;

import com.xlythe.sms.MessageActivity;
import com.xlythe.textmanager.text.ShadowContact;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;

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

    @Test
    @Config(minSdk = 28)
    public void aShareTargetHasAnAdaptiveIcon() {
        Icon icon = FetchChooserTargetService.getIcon(context,
                Collections.singleton(ShadowContact.getInstance("+1 555-010-0171", "Ana")));

        assertEquals(Icon.TYPE_ADAPTIVE_BITMAP, icon.getType());
    }

    @Test
    @Config(maxSdk = 25)
    public void beforeAndroid8AShareTargetKeepsItsRoundAvatar() {
        Icon icon = FetchChooserTargetService.getIcon(context,
                Collections.singleton(ShadowContact.getInstance("+1 555-010-0171", "Ana")));

        // Icon#getType() is Android 9's, but its description names the type on every version.
        assertTrue(icon.toString(), icon.toString().startsWith("Icon(typ=BITMAP"));
    }
}
