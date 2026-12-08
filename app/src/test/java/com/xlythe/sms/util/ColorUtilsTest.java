package com.xlythe.sms.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public class ColorUtilsTest {
    // The fallback for conversations without a known id, which no real conversation should get.
    private static final int GREY = 0xff858585;
    private static final int DARK_GREY = 0xff7a7a7a;

    @Test
    public void everyThreadMapsToOneOfThirteenColorsAndItsDarkShade() {
        for (long thread = 0; thread < 13; thread++) {
            assertNotEquals(GREY, ColorUtils.getColor(thread));
            assertNotEquals(DARK_GREY, ColorUtils.getDarkColor(thread));
            assertEquals(ColorUtils.getColor(thread), ColorUtils.getColor(thread + 13));
            assertEquals(ColorUtils.getDarkColor(thread), ColorUtils.getDarkColor(thread + 13));
        }
    }

    @Test
    public void largeThreadIdsKeepTheirShadePaired() {
        long thread = Integer.MAX_VALUE + 1L;
        assertEquals(ColorUtils.getColor(thread % 13), ColorUtils.getColor(thread));
        assertEquals(ColorUtils.getDarkColor(thread % 13), ColorUtils.getDarkColor(thread));
    }

    @Test
    public void unknownThreadsAreGrey() {
        assertEquals(GREY, ColorUtils.getColor(-1));
        assertEquals(DARK_GREY, ColorUtils.getDarkColor(-1));
    }
}
