package com.xlythe.textmanager.text.util;

import static org.junit.Assert.assertEquals;

import android.content.Intent;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Reads the message text an sms: link carries, which escapes it with '%' as URIs do. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class MessageUtilsBodyTest {
    @Test
    public void aPlusSignStaysAPlusSign() {
        assertEquals("1+1=2", bodyOf("sms:+12025550147?body=1%2B1%3D2"));
    }

    @Test
    public void anUnescapedPlusSignStaysAPlusSign() {
        assertEquals("C++ tonight", bodyOf("sms:+12025550147?body=C++%20tonight"));
    }

    @Test
    public void aPercentSignIsReadOnce() {
        assertEquals("50% off", bodyOf("sms:+12025550147?body=50%25%20off"));
    }

    @Test
    public void anEscapedAmpersandStaysInTheBody() {
        assertEquals("Tom & Jerry", bodyOf("sms:+12025550147?body=Tom%20%26%20Jerry"));
    }

    @Test
    public void otherParametersAreLeftOut() {
        assertEquals("See you", bodyOf("smsto:+12025550147?subject=Hi&body=See%20you"));
    }

    @Test
    public void unicodeIsUnescaped() {
        assertEquals("café ☕", bodyOf("sms:+12025550147?body=caf%C3%A9%20%E2%98%95"));
    }

    private static String bodyOf(String uri) {
        return MessageUtils.getBody(new Intent(Intent.ACTION_SENDTO, Uri.parse(uri)));
    }
}
