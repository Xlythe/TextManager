package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;

import android.Manifest;
import android.content.Context;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowSubscriptionManager;
import org.robolectric.shadows.ShadowTelephonyManager;

import java.util.HashSet;
import java.util.Set;

/**
 * The user's own number when the default SMS app holds READ_SMS but the user has denied it
 * READ_PHONE_NUMBERS, which SubscriptionManager asks for from Android 13.
 */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 33, manifest = Config.NONE)
public class OwnNumberTest {
    /** The number of the user's SIM. */
    private static final String SELF = "+12025550101";

    /** Two friends in the group. */
    private static final String ADA = "+12025550147";
    private static final String GRACE = "+12025550148";

    /** The app reading the number. */
    private final Context context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(RuntimeEnvironment.getApplication());
        app.grantPermissions(Manifest.permission.READ_SMS);
        ShadowSubscriptionManager subscriptions = Shadow.extract(context.getSystemService(SubscriptionManager.class));
        subscriptions.setReadPhoneNumbersPermission(false);
        subscriptions.setPhoneNumber(1, SELF);
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(1);
        TelephonyManager phone = context.getSystemService(TelephonyManager.class);
        ShadowTelephonyManager sim = Shadow.extract(phone);
        sim.setLine1Number(SELF);
        sim.setSimCountryIso("us");
        sim.setTelephonyManagerForSubscriptionId(1, phone);
    }

    @Test
    public void theSimsNumberIsReadWithoutThePhoneNumbersPermission() {
        assertEquals(SELF, TextManager.getInstance(context).getPhoneNumber());
    }

    @Test
    public void aGroupLeavesOutTheUserWithoutThePhoneNumbersPermission() {
        Text text = new Text.DebugBuilder().addRecipients(context, SELF, ADA, GRACE).subscriptionId(1).message("Hi").build();
        Set<String> numbers = new HashSet<>();
        for (Contact member : TextManager.getInstance(context).getMembersExceptMe(text).get()) {
            numbers.add(member.getNumber());
        }
        Set<String> expected = new HashSet<>();
        expected.add(ADA);
        expected.add(GRACE);
        assertEquals(expected, numbers);
    }
}
