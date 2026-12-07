package com.xlythe.sms.pojo;

import static org.junit.Assert.assertEquals;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class StickerTest {
    // Resolves the sticker resources.
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void stickersPointAtTheirRawResource() {
        Sticker sticker = new Sticker(1, 2);

        assertEquals(1, sticker.getThumbnail());
        assertEquals("android.resource://" + context.getPackageName() + "/2", sticker.getUri(context).toString());
    }
}
