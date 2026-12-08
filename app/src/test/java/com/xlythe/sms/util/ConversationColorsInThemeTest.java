package com.xlythe.sms.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.core.content.ContextCompat;

import com.xlythe.sms.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * The 13 conversation colours as each theme draws them: as they are in the light theme, and in the
 * dark theme each at least 3:1 against the surfaces it sits on.
 */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class ConversationColorsInThemeTest {
    // The contrast a shape or icon needs against what's around it (WCAG 1.4.11).
    private static final double NON_TEXT_CONTRAST = 3;
    // The threads whose colours the dark theme draws a shade lighter: purple, deep purple, indigo.
    private static final long[] LIGHTENED = {2, 3, 4};

    // The application whose resources hold the scheme.
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    @Config(qualifiers = "night")
    public void everyColourStandsOutOnTheDarkSurfaces() {
        int surface = ContextCompat.getColor(context, R.color.scheme_surface);
        int container = ContextCompat.getColor(context, R.color.scheme_surface_container);
        for (long thread = 0; thread < 13; thread++) {
            int color = ColorUtils.getColor(context, thread);
            double onSurface = androidx.core.graphics.ColorUtils.calculateContrast(color, surface);
            double onContainer = androidx.core.graphics.ColorUtils.calculateContrast(color, container);
            assertTrue("Thread " + thread + " on the surface: " + onSurface, onSurface >= NON_TEXT_CONTRAST);
            assertTrue("Thread " + thread + " on the composer: " + onContainer, onContainer >= NON_TEXT_CONTRAST);
        }
    }

    @Test
    @Config(qualifiers = "night")
    public void theDarkThemeChangesOnlyTheShadeOfPurpleDeepPurpleAndIndigo() {
        for (long thread = 0; thread < 13; thread++) {
            if (isLightened(thread)) {
                assertNotEquals(ColorUtils.getColor(thread), ColorUtils.getColor(context, thread));
            } else {
                assertEquals(ColorUtils.getColor(thread), ColorUtils.getColor(context, thread));
            }
        }
    }

    @Test
    @Config(qualifiers = "notnight")
    public void theLightThemeKeepsEveryColourAsItIs() {
        for (long thread = 0; thread < 13; thread++) {
            assertEquals(ColorUtils.getColor(thread), ColorUtils.getColor(context, thread));
        }
    }

    private static boolean isLightened(long thread) {
        for (long lightened : LIGHTENED) {
            if (thread == lightened) return true;
        }
        return false;
    }
}
