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
import android.widget.FrameLayout;
import android.widget.TextView;
import com.xlythe.sms.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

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
}
