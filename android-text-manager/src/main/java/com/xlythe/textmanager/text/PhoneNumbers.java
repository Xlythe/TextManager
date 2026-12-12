package com.xlythe.textmanager.text;

import android.content.Context;
import android.os.Build;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.text.TextUtils;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber;
import com.google.i18n.phonenumbers.geocoding.PhoneNumberOfflineGeocoder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Offline lookup using international numbering-plan metadata. Input regions are ISO country codes.
 */
public final class PhoneNumbers {
    private PhoneNumbers() {}

    /**
     * Formats a number for display using the default SMS SIM, then the network or locale.
     * International numbers retain their calling code. Unrecognized addresses pass through.
     */
    public static String format(Context context, String number) {
        return formatForRegion(number, dialingRegion(context, -1));
    }

    static String formatForRegion(String address, String region) {
        PhoneNumber number = parse(address, region);
        if (number == null) return address;
        PhoneNumberUtil util = PhoneNumberUtil.getInstance();
        return util.formatInOriginalFormat(number, region.toUpperCase(Locale.US));
    }

    static String dialingRegion(Context context, int subscription) {
        try {
            if (Build.VERSION.SDK_INT >= 24 && subscription < 0) {
                subscription = SubscriptionManager.getDefaultSmsSubscriptionId();
            }
            TelephonyManager phone = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
            if (phone != null) {
                if (Build.VERSION.SDK_INT >= 24 && subscription >= 0) phone = phone.createForSubscriptionId(subscription);
                if (phone != null) {
                    String iso = phone.getSimCountryIso();
                    if (!TextUtils.isEmpty(iso)) return iso;
                    iso = phone.getNetworkCountryIso();
                    if (!TextUtils.isEmpty(iso)) return iso;
                }
            }
        } catch (SecurityException | UnsupportedOperationException unavailable) {
            // Devices without a usable telephony subscription can still resolve local contacts.
        }
        return Locale.getDefault().getCountry();
    }

    private static PhoneNumber parse(String address, String region) {
        if (address == null || !address.matches("[+\\p{Nd}() .\\-/]+")) return null;
        PhoneNumberUtil util = PhoneNumberUtil.getInstance();
        try {
            PhoneNumber number =
                    util.parseAndKeepRawInput(address, region == null ? "ZZ" : region.toUpperCase(Locale.US));
            return util.isPossibleNumberWithReason(number)
                            == PhoneNumberUtil.ValidationResult.IS_POSSIBLE
                    ? number
                    : null;
        } catch (NumberParseException e) {
            return null;
        }
    }

    /** Returns a lookup key. Short codes, service codes and alphanumeric addresses stay intact. */
    public static String normalize(String address, String region) {
        PhoneNumber number = parse(address, region);
        return number == null
                ? address
                : PhoneNumberUtil.getInstance()
                        .format(number, PhoneNumberUtil.PhoneNumberFormat.E164);
    }

    /** ISO region codes for a calling code. Shared plans may cover several regions. */
    public static List<String> regionsForCallingCode(int callingCode) {
        return Collections.unmodifiableList(
                new ArrayList<>(
                        PhoneNumberUtil.getInstance().getRegionCodesForCountryCode(callingCode)));
    }

    /** Geographic area code without the national trunk prefix, or an empty string. */
    public static String areaCode(String address, String region) {
        PhoneNumber number = parse(address, region);
        if (number == null) return "";
        PhoneNumberUtil util = PhoneNumberUtil.getInstance();
        int length = util.getLengthOfGeographicalAreaCode(number);
        return util.getNationalSignificantNumber(number).substring(0, length);
    }

    /**
     * Localized area or country from the numbering plan. An unknown prefix returns an empty string.
     */
    public static String describe(String address, String region, Locale language) {
        PhoneNumber number = parse(address, region);
        return number == null
                ? ""
                : PhoneNumberOfflineGeocoder.getInstance()
                        .getDescriptionForNumber(number, language);
    }
}
