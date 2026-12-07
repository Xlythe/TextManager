package com.xlythe.sms.drawable;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.util.TypedValue;

import com.xlythe.sms.util.BitmapUtils;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.ShadowContact;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * A launcher masks an adaptive icon to its own shape, so a conversation's icon must be opaque to its
 * corners. Any transparency there would show through as the plate the icon was meant to avoid.
 */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 26)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AdaptiveProfileIconTest {
    // The application the icons are drawn for.
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void onePersonsColourReachesEveryCorner() {
        Contact ana = ShadowContact.getInstance("+1 555-010-0171", "Ana");

        Bitmap icon = AdaptiveProfileIcon.create(context, Collections.singleton(ana));

        assertEquals(Math.round(dp(108)), icon.getWidth());
        assertEquals(icon.getWidth(), icon.getHeight());
        int colour = new ProfileDrawable(context, ana).getBackgroundColor(ana);
        assertEquals(255, Color.alpha(colour));
        for (int[] corner : corners(icon)) {
            assertEquals(colour, icon.getPixel(corner[0], corner[1]));
        }
    }

    @Test
    public void aNumberWithoutANameIsFullBleedToo() {
        Contact stranger = ShadowContact.getInstance("+1 555-010-0172");

        Bitmap icon = AdaptiveProfileIcon.create(context, Collections.singleton(stranger));

        for (int[] corner : corners(icon)) {
            assertEquals(255, Color.alpha(icon.getPixel(corner[0], corner[1])));
        }
    }

    @Test
    public void aGroupSitsOnAnOpaqueSquare() {
        Set<Contact> group = new HashSet<>(Arrays.asList(
                ShadowContact.getInstance("+1 555-010-0173", "Ben"),
                ShadowContact.getInstance("+1 555-010-0174", "Cleo"),
                ShadowContact.getInstance("+1 555-010-0175", "Dev")));

        Bitmap icon = AdaptiveProfileIcon.create(context, group);

        for (int[] corner : corners(icon)) {
            assertEquals(0xff757575, icon.getPixel(corner[0], corner[1]));
        }
    }

    @Test
    public void theAvatarInNotificationsStaysRound() {
        Contact ana = ShadowContact.getInstance("+1 555-010-0171", "Ana");

        Bitmap avatar = BitmapUtils.toBitmap(new ProfileDrawable(context, ana));

        assertEquals(0, Color.alpha(avatar.getPixel(0, 0)));
        assertEquals(255, Color.alpha(avatar.getPixel(avatar.getWidth() / 2, avatar.getHeight() / 8)));
    }

    private float dp(int dp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, context.getResources().getDisplayMetrics());
    }

    private static int[][] corners(Bitmap icon) {
        int last = icon.getWidth() - 1;
        return new int[][] {{0, 0}, {last, 0}, {0, last}, {last, last}};
    }
}
