package com.xlythe.sms.codes;

import android.app.KeyguardManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.xlythe.sms.R;
import com.xlythe.textmanager.text.Text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A contiguous 4–8 digit code with an adjoining verification label. */
public final class VerificationCode {
    private static final String LABEL = "(?:verification(?:[ -]code)?|otp|one[ -]time (?:code|password)|code)";
    private static final String NON_VERIFICATION =
            "(?:order|tracking|invoice|postal|zip|product|promo|discount|coupon|reference|shipment)";
    private static final String NUMBER_LABEL = "(?:[ -](?:number|confirmation|reference))?";
    private static final String FOLLOWING_CONNECTOR = "^\\s*(?:(?:is|as)\\s+)?";
    private static final Pattern BEFORE = Pattern.compile(
            "\\b(" + LABEL + ")(?:\\s+is)?\\s*[:#=–—-]?\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern AFTER = Pattern.compile(
            FOLLOWING_CONNECTOR + "(?:(?:your|the)\\s+(?:[\\p{L}][\\p{L}\\p{N}.'-]*\\s+){0,3})?"
                    + "\\b" + LABEL + "\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NON_VERIFICATION_BEFORE =
            Pattern.compile("\\b" + NON_VERIFICATION + NUMBER_LABEL + "[ \\t]+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NON_VERIFICATION_AFTER =
            Pattern.compile(FOLLOWING_CONNECTOR + "(?:(?:your|the)\\s+)?"
                    + NON_VERIFICATION + NUMBER_LABEL + "[ -]code\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIGITS = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?<![0-9][-./])[0-9]{4,8}(?![\\p{L}\\p{N}]|[-./][0-9])");

    private final String digits;
    public final int start;
    public final int end;

    private VerificationCode(String digits, int start, int end) {
        this.digits = digits;
        this.start = start;
        this.end = end;
    }

    @Nullable
    public static VerificationCode from(Text message) {
        return message.isIncoming() && !message.isMms() ? fromBody(message.getBody()) : null;
    }

    @Nullable
    static VerificationCode fromBody(@Nullable String body) {
        if (body == null) return null;
        Matcher candidates = DIGITS.matcher(body);
        VerificationCode detected = null;
        while (candidates.find()) {
            String before = body.substring(Math.max(0, candidates.start() - 64), candidates.start());
            String after = body.substring(candidates.end(), Math.min(body.length(), candidates.end() + 64));
            Matcher preceding = BEFORE.matcher(before);
            boolean hasLabelBefore = preceding.find();
            boolean isOtherCode = hasLabelBefore && preceding.group(1).equalsIgnoreCase("code")
                    && NON_VERIFICATION_BEFORE.matcher(before.substring(0, preceding.start())).find();
            if (isOtherCode || NON_VERIFICATION_AFTER.matcher(after).find()) continue;
            if (!hasLabelBefore && !AFTER.matcher(after).find()) continue;

            String digits = candidates.group();
            if (detected != null && !detected.digits.equals(digits)) return null;
            if (detected == null) detected = new VerificationCode(digits, candidates.start(), candidates.end());
        }
        return detected;
    }

    public void copy(Context context) {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        if (keyguard == null || keyguard.isKeyguardLocked() || keyguard.isDeviceLocked()) return;
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        ClipData clip = ClipData.newPlainText(context.getString(R.string.verification_code), digits);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        clip.getDescription().setExtras(extras);
        clipboard.setPrimaryClip(clip);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, R.string.verification_code_copied, Toast.LENGTH_SHORT).show();
        }
    }
}
