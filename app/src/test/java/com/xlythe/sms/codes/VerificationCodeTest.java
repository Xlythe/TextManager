package com.xlythe.sms.codes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class VerificationCodeTest {
    @Test public void aVerificationLabelCanComeBeforeOrAfterTheCode() {
        check("Your verification code is 0456. It expires in 10 minutes.", "0456");
        check("OTP: 12345678", "12345678");
        check("451920 is your one-time code.", "451920");
        check("451920 is your Fetch verification code.", "451920");
        check("Use 451920 as your verification code.", "451920");
        check("Your code is:\n0456", "0456");
        check("Code: 901234. Order number 765432", "901234");
    }

    @Test public void orderNumbersAndUnrelatedDigitRunsAreNotCodes() {
        for (String body : new String[] {
                "Order number 765432. Use the tracking link for updates.",
                "Your order code is 765432.",
                "Your order confirmation code is 765432.",
                "451920 is your tracking code.",
                "Your discount code: 123456",
                "Verification succeeded. Order number 123456.",
                "Your code is 123.",
                "OTP: 123456789",
                "Code: abc123456def",
                "Code: 123456-1234",
                "OTP: 123456 or code: 654321"
        }) {
            assertNull(body, VerificationCode.fromBody(body));
        }
    }

    private static void check(String body, String digits) {
        VerificationCode code = VerificationCode.fromBody(body);
        assertNotNull(body, code);
        assertEquals(digits, body.substring(code.start, code.end));
    }
}
