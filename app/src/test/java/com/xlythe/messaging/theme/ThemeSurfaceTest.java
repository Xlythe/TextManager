package com.xlythe.messaging.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import com.xlythe.sms.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

/** Text under a conversation theme reads on the surface behind it. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ThemeSurfaceTest {
  // A light theme's brown text, as Bugcat Capoo - Lucky's
  private static final int BROWN = 0xff643719;
  // A theme's beige background
  private static final int BEIGE = 0xfff5e7c6;
  // The dark app's card surface
  private static final int DARK_CARD = 0xff232323;
  // A light blue status bar over a white bar, as Rascal Laundry's
  private static final int LIGHT_BLUE = 0xff92d2e4;
  // A navy bar, as Bugcat Capoo - Lucky's
  private static final int NAVY = 0xff263c60;
  // A dark theme's surface
  private static final int NEAR_BLACK = 0xff11140f;

  private final Context context = RuntimeEnvironment.getApplication();

  @Test
  public void aThemeColourThatReadsIsKept() {
    assertEquals(BROWN, ThemedMessagingActivity.readable(BROWN, BEIGE));
  }

  @Test
  public void aThemeColourThatDoesNotReadGivesWayToBlackOrWhite() {
    assertEquals(Color.WHITE, ThemedMessagingActivity.readable(BROWN, DARK_CARD));
    assertEquals(Color.BLACK, ThemedMessagingActivity.readable(0xffd9d9d9, BEIGE));
  }

  @Test
  public void onlyBackgroundsThatHideWhatsBehindCountAsSurfaces() {
    assertFalse(ThemedMessagingActivity.paints(null));
    assertFalse(ThemedMessagingActivity.paints(new ColorDrawable(Color.TRANSPARENT)));
    assertTrue(ThemedMessagingActivity.paints(new ColorDrawable(DARK_CARD)));
    // A press ripple alone, as selectableItemBackground is, is clear.
    assertFalse(ThemedMessagingActivity.paints(
            new RippleDrawable(ColorStateList.valueOf(Color.GRAY), null, new ColorDrawable(Color.WHITE))));
    assertTrue(ThemedMessagingActivity.paints(
            new RippleDrawable(ColorStateList.valueOf(Color.GRAY), new ColorDrawable(DARK_CARD), null)));
    GradientDrawable shape = new GradientDrawable();
    assertFalse(ThemedMessagingActivity.paints(shape));
    // An outline, inset as a pill in a taller touch target, is clear inside.
    shape.setColor(Color.TRANSPARENT);
    shape.setStroke(2, Color.GRAY);
    assertFalse(ThemedMessagingActivity.paints(new InsetDrawable(shape, 0, 14, 0, 14)));
    shape.setColor(DARK_CARD);
    assertTrue(ThemedMessagingActivity.paints(new InsetDrawable(shape, 0, 14, 0, 14)));
  }

  @Test
  public void textOnASurfaceTheThemePaintedTakesTheThemesPair() {
    FrameLayout root = new FrameLayout(context);
    ThemedMessagingActivity.Surface page = new ThemedMessagingActivity.Surface(BEIGE, BROWN, BROWN);
    root.setTag(R.id.messaging_theme_surface, page);
    FrameLayout row = new FrameLayout(context);
    TextView text = new TextView(context);
    row.addView(text);
    root.addView(row);

    assertSame(page, ThemedMessagingActivity.surfaceBehind(text));
  }

  @Test
  public void textOnASurfaceTheAppPaintedKeepsTheAppsColour() {
    FrameLayout root = new FrameLayout(context);
    root.setTag(R.id.messaging_theme_surface, new ThemedMessagingActivity.Surface(BEIGE, BROWN, BROWN));
    FrameLayout card = new FrameLayout(context);
    card.setBackgroundColor(DARK_CARD);
    TextView text = new TextView(context);
    card.addView(text);
    root.addView(card);

    assertNull(ThemedMessagingActivity.surfaceBehind(text));
  }

  @Test
  public void textTheAppRecoloursOnAThemeSurfaceGetsTheThemesColourBack() {
    FrameLayout root = new FrameLayout(context);
    root.setTag(R.id.messaging_theme_surface, new ThemedMessagingActivity.Surface(BEIGE, BROWN, BROWN));
    TextView status = new TextView(context);
    root.addView(status);
    ThemedMessagingActivity.colorText(status, /* secondary= */ true);
    assertEquals(BROWN, status.getCurrentTextColor());

    // An adapter that rebinds the row in place puts its own grey back.
    status.setTextColor(0xffa8a8a8);
    ThemedMessagingActivity.recolorText(root);

    assertEquals(BROWN, status.getCurrentTextColor());
  }

  @Test
  public void textOnASurfaceTheAppPaintedIsNotRecoloured() {
    FrameLayout card = new FrameLayout(context);
    card.setBackgroundColor(DARK_CARD);
    TextView title = new TextView(context);
    title.setTextColor(Color.WHITE);
    card.addView(title);
    ThemedMessagingActivity.colorText(title, /* secondary= */ false);
    ThemedMessagingActivity.recolorText(card);

    assertEquals(Color.WHITE, title.getCurrentTextColor());
  }

  @Test
  public void aConversationIsLightOrDarkAsItsThemeIs() {
    assertEquals(AppCompatDelegate.MODE_NIGHT_NO, ThemedMessagingActivity.nightModeOn(BEIGE));
    assertEquals(AppCompatDelegate.MODE_NIGHT_NO, ThemedMessagingActivity.nightModeOn(Color.WHITE));
    assertEquals(AppCompatDelegate.MODE_NIGHT_YES, ThemedMessagingActivity.nightModeOn(NEAR_BLACK));
    assertEquals("no theme leaves the app's own mode",
        AppCompatDelegate.MODE_NIGHT_UNSPECIFIED, ThemedMessagingActivity.nightMode(null));
  }

  @Test
  public void statusBarIconsAreDarkOnALightBarAndLightOnADarkOne() {
    assertTrue(ThemedMessagingActivity.darkReadsBetterOn(LIGHT_BLUE));
    assertTrue(ThemedMessagingActivity.darkReadsBetterOn(BEIGE));
    assertFalse(ThemedMessagingActivity.darkReadsBetterOn(NAVY));
  }

  @Test
  public void aFailedSendStaysRedAndReadsOnTheThemesSurface() {
    FrameLayout root = new FrameLayout(context);
    root.setTag(R.id.messaging_theme_surface, new ThemedMessagingActivity.Surface(NAVY, Color.WHITE, Color.WHITE));
    TextView status = new TextView(context);
    status.setTextColor(ContextCompat.getColor(context, R.color.messaging_theme_error));
    root.addView(status);

    ThemedMessagingActivity.colorText(status, /* secondary= */ true);

    int shown = status.getCurrentTextColor();
    assertTrue(ColorUtils.calculateContrast(shown, NAVY) >= 4.5);
    assertTrue("still red", Color.red(shown) > Color.green(shown) && Color.red(shown) > Color.blue(shown));
  }

  @Test
  public void textTheAppTurnsRedOrBackIsColouredForWhatItIsNow() {
    FrameLayout root = new FrameLayout(context);
    root.setTag(R.id.messaging_theme_surface, new ThemedMessagingActivity.Surface(BEIGE, BROWN, BROWN));
    TextView status = new TextView(context);
    root.addView(status);
    ThemedMessagingActivity.colorText(status, /* secondary= */ true);
    assertEquals(BROWN, status.getCurrentTextColor());

    // The send fails and the adapter rebinds the row in place.
    status.setTextColor(ContextCompat.getColor(context, R.color.messaging_theme_error));
    ThemedMessagingActivity.recolorText(root);
    int failed = status.getCurrentTextColor();
    assertTrue(Color.red(failed) > Color.green(failed));
    assertTrue(ColorUtils.calculateContrast(failed, BEIGE) >= 4.5);

    // A retry goes through, and the status turns back to the app's grey.
    status.setTextColor(0xffa8a8a8);
    ThemedMessagingActivity.recolorText(root);
    assertEquals(BROWN, status.getCurrentTextColor());
  }

  @Test
  public void aColourThatReadsIsKeptWhenShaded() {
    assertEquals(BROWN, ThemedMessagingActivity.legible(BROWN, BEIGE));
  }

  @Test
  public void theComposersFieldStandsApartFromItsBandButOnlyJust() {
    for (int band : new int[] {Color.WHITE, BEIGE, LIGHT_BLUE}) {
      int field = ThemedMessagingActivity.field(band);
      double contrast = ColorUtils.calculateContrast(field, band);
      assertTrue("a light band's field is darker", ColorUtils.calculateLuminance(field) < ColorUtils.calculateLuminance(band));
      assertTrue(contrast >= 1.17 && contrast < 1.3);
    }
    for (int band : new int[] {NAVY, NEAR_BLACK}) {
      int field = ThemedMessagingActivity.field(band);
      double contrast = ColorUtils.calculateContrast(field, band);
      assertTrue("a dark band's field is lighter", ColorUtils.calculateLuminance(field) > ColorUtils.calculateLuminance(band));
      assertTrue(contrast >= 1.29 && contrast < 1.45);
    }
  }

  @Test
  public void aScreenAskedTwiceToRecreateIsRecreatedOnce() {
    CountingScreen.created = 0;
    CountingScreen screen = Robolectric.buildActivity(CountingScreen.class).setup().get();

    screen.recreate();
    screen.recreate();
    ShadowLooper.idleMainLooper();

    assertEquals("the first screen and one recreation", 2, CountingScreen.created);
  }

  /** A themed screen with nothing on it, which counts how many times one is created. */
  public static class CountingScreen extends ThemedMessagingActivity {
    // How many have been created since the test reset the count
    static int created;

    @Override protected void onCreate(Bundle state) {
      super.onCreate(state);
      created++;
    }
  }
}
