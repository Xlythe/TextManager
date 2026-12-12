package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.content.Context;
import android.os.Parcel;
import android.telephony.TelephonyManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowSubscriptionManager;
import org.robolectric.shadows.ShadowTelephonyManager;

import java.util.Locale;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {29, 35}, manifest = Config.NONE, shadows = SimFormattingTest.Line.class)
public class SimFormattingTest {
    private final Locale original = Locale.getDefault();
    private final Context context = RuntimeEnvironment.getApplication();
    // The stock shadow shares a single SIM country across all TelephonyManager instances.
    @Implements(TelephonyManager.class)
    public static class Line extends ShadowTelephonyManager {
        String country;

        @Implementation
        @Override protected String getSimCountryIso() {
            return country;
        }
    }

    private Line sms;

    @Before public void setUp() {
        Locale.setDefault(Locale.forLanguageTag("he-IL"));
        Line phone = Shadow.extract(context.getSystemService(TelephonyManager.class));
        phone.country = "il";
        TelephonyManager us = Shadow.newInstanceOf(TelephonyManager.class);
        sms = Shadow.extract(us);
        sms.country = "us";
        phone.setTelephonyManagerForSubscriptionId(1, us);
        TelephonyManager uk = Shadow.newInstanceOf(TelephonyManager.class);
        ((Line) Shadow.extract(uk)).country = "gb";
        phone.setTelephonyManagerForSubscriptionId(2, uk);
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(1);
    }

    @After public void restoreLocale() {
        Locale.setDefault(original);
    }

    @Test public void followsDefaultSmsLineAcrossLanguagesAndSimChanges() {
        assertEquals("(415) 555-0178", PhoneNumbers.format(context, "4155550178"));
        Locale.setDefault(Locale.JAPAN);
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(2);
        assertEquals("020 7946 0018", PhoneNumbers.format(context, "02079460018"));
        assertEquals("+1 202-555-0148", PhoneNumbers.format(context, "+12025550148"));
    }

    @Test public void unknownContactKeepsRawAddressAndConversationRegionAcrossParcel() {
        TextManager manager = TextManager.getInstance(context);
        assertEquals("(415) 555-0178", manager.lookupContact("4155550178").getDisplayName());
        Contact contact = manager.lookupContact("02079460018", 2);
        assertEquals("020 7946 0018", contact.getDisplayName());
        assertEquals("02079460018", contact.getNumber());
        assertFalse(contact.hasName());
        Parcel parcel = Parcel.obtain();
        try {
            new Contact("123", "Alice").writeToParcel(parcel, 0);
            contact.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            assertEquals("Alice", Contact.CREATOR.createFromParcel(parcel).getDisplayName());
            assertEquals("020 7946 0018", Contact.CREATOR.createFromParcel(parcel).getDisplayName());
        } finally {
            parcel.recycle();
        }
    }

    @Test public void usesNetworkThenLocaleWhenSimCountryIsUnknown() {
        sms.country = "";
        sms.setNetworkCountryIso("gb");
        assertEquals("020 7946 0018", PhoneNumbers.format(context, "02079460018"));
        sms.setNetworkCountryIso("");
        Locale.setDefault(Locale.US);
        assertEquals("(415) 555-0178", PhoneNumbers.format(context, "4155550178"));
    }

    @Test public void leavesNonPhoneAddressesAlone() {
        for (String address : new String[] {null, "", "911", "*123#", "INFO", "a@example.com"}) {
            assertEquals(address, PhoneNumbers.format(context, address));
        }
    }
}
