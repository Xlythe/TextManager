package com.xlythe.sms.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;

import androidx.annotation.AttrRes;
import androidx.annotation.ColorInt;
import androidx.annotation.ColorRes;
import androidx.core.content.ContextCompat;

import com.xlythe.sms.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * Fetch's teal as it has always been, in both themes: #009688 for the app bar and accents, #00897B
 * for the status bar. Every conversation colour is as light as the teal, and its status bar as light
 * as the teal's.
 */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class BrandTealTest {
    // The brand teal: primary, the app bar and accents.
    @ColorInt
    private static final int TEAL = 0xff009688;
    // The brand's darker teal, for the status bar.
    @ColorInt
    private static final int STATUS_BAR_TEAL = 0xff00897b;
    // How far a conversation colour's tone (CIELAB L*, which HCT's tone is) may sit from its teal's:
    // what rounding to 8-bit channels moves it.
    private static final double TONE_TOLERANCE = 0.5;
    // The contrast a shape or icon needs against what's around it (WCAG 1.4.11).
    private static final double NON_TEXT_CONTRAST = 3;

    // The application whose resources hold both themes' colours.
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    @Config(qualifiers = "notnight")
    public void theLightThemeKeepsTheBrandTeal() {
        assertBrandTeal();
    }

    @Test
    @Config(qualifiers = "night")
    public void theDarkThemeKeepsTheBrandTeal() {
        assertBrandTeal();
    }

    @Test
    public void everyConversationIsAsLightAsTheTeal() {
        for (long thread = 0; thread < 13; thread++) {
            assertEquals("Thread " + thread, tone(TEAL), tone(ColorUtils.getColor(thread)), TONE_TOLERANCE);
        }
        assertEquals(TEAL, ColorUtils.getColor(8));
    }

    @Test
    public void everyConversationsStatusBarIsAsLightAsTheTealsStatusBar() {
        for (long thread = 0; thread < 13; thread++) {
            assertEquals("Thread " + thread, tone(STATUS_BAR_TEAL), tone(ColorUtils.getDarkColor(thread)), TONE_TOLERANCE);
        }
        assertEquals(STATUS_BAR_TEAL, ColorUtils.getDarkColor(8));
    }

    @Test
    @Config(qualifiers = "notnight")
    public void everyConversationStandsOutInTheLightTheme() {
        assertStandsOut();
    }

    @Test
    @Config(qualifiers = "night")
    public void everyConversationStandsOutInTheDarkTheme() {
        assertStandsOut();
    }

    private void assertBrandTeal() {
        assertEquals(TEAL, color(R.color.scheme_primary));
        assertEquals(TEAL, color(R.color.app_bar));
        assertEquals(STATUS_BAR_TEAL, color(R.color.status_bar));
        Context theme = new ContextThemeWrapper(context, R.style.AppTheme);
        assertEquals(TEAL, attr(theme, androidx.appcompat.R.attr.colorPrimary));
        assertEquals(TEAL, attr(theme, androidx.appcompat.R.attr.colorAccent));
        assertEquals(STATUS_BAR_TEAL, attr(theme, androidx.appcompat.R.attr.colorPrimaryDark));
        assertEquals(STATUS_BAR_TEAL, attr(theme, android.R.attr.statusBarColor));
    }

    /** Each conversation colour against the surfaces it sits on: the page, the composer and a row. */
    private void assertStandsOut() {
        int[] surfaces = {color(R.color.scheme_surface), color(R.color.composer), color(R.color.list_row)};
        for (long thread = 0; thread < 13; thread++) {
            int conversation = ColorUtils.getColor(thread);
            for (int surface : surfaces) {
                double contrast = androidx.core.graphics.ColorUtils.calculateContrast(conversation, surface);
                assertTrue("Thread " + thread + " on #" + Integer.toHexString(surface) + ": " + contrast,
                        contrast >= NON_TEXT_CONTRAST);
            }
        }
    }

    @ColorInt
    private int color(@ColorRes int id) {
        return ContextCompat.getColor(context, id);
    }

    @ColorInt
    private static int attr(Context theme, @AttrRes int attr) {
        TypedValue value = new TypedValue();
        assertTrue(theme.getTheme().resolveAttribute(attr, value, true));
        return value.resourceId != 0 ? ContextCompat.getColor(theme, value.resourceId) : value.data;
    }

    private static double tone(@ColorInt int color) {
        double[] lab = new double[3];
        androidx.core.graphics.ColorUtils.colorToLAB(color, lab);
        return lab[0];
    }
}
