package com.xlythe.sms.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.ShapeDrawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class BitmapUtilsTest {
    // Supplies the resources the drawables are built with.
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void bitmapDrawablesReturnTheirOwnBitmap() {
        Bitmap bitmap = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888);

        assertSame(bitmap, BitmapUtils.toBitmap(new BitmapDrawable(context.getResources(), bitmap)));
    }

    @Test
    public void sizedDrawablesKeepTheirSize() {
        ShapeDrawable shape = new ShapeDrawable();
        shape.setIntrinsicWidth(20);
        shape.setIntrinsicHeight(10);

        Bitmap bitmap = BitmapUtils.toBitmap(shape);

        assertEquals(20, bitmap.getWidth());
        assertEquals(10, bitmap.getHeight());
    }

    @Test
    public void unsizedDrawablesBecomeASinglePixel() {
        Bitmap bitmap = BitmapUtils.toBitmap(new ColorDrawable(Color.RED));

        assertEquals(1, bitmap.getWidth());
        assertEquals(1, bitmap.getHeight());
    }

    @Test
    public void emptyBitmapDrawablesBecomeASinglePixel() {
        Bitmap bitmap = BitmapUtils.toBitmap(new BitmapDrawable(context.getResources(), (Bitmap) null));

        assertEquals(1, bitmap.getWidth());
    }
}
