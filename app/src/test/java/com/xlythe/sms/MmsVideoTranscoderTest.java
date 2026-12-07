package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.io.IOException;

@RunWith(RobolectricTestRunner.class)
public class MmsVideoTranscoderTest {
    // A typical carrier MMS size limit, which the bit rates are planned to fit.
    private static final int BUDGET = 300 * 1024;

    @Test
    public void audioGetsAFifthOfTheBudgetWithinVoiceAndMusicBounds() {
        assertEquals(0, MmsVideoTranscoder.audioBitrate(BUDGET, 10_000, false));
        assertEquals(16_000, MmsVideoTranscoder.audioBitrate(BUDGET, 600_000, true));
        assertEquals(44_236, MmsVideoTranscoder.audioBitrate(BUDGET, 10_000, true));
        assertEquals(64_000, MmsVideoTranscoder.audioBitrate(BUDGET, 1_000, true));
    }

    @Test
    public void videoGetsTheRestOfTheBudgetUpToFourMegabits() {
        int audio = MmsVideoTranscoder.audioBitrate(BUDGET, 10_000, true);
        assertEquals(221_184 - audio, MmsVideoTranscoder.videoBitrate(BUDGET, 10_000, audio));
        assertEquals(4_000_000, MmsVideoTranscoder.videoBitrate(100 * 1024 * 1024, 1_000, 0));
    }

    @Test
    public void lowerBitratesGetSmallerFramesButNeverLargerThanTheSource() {
        assertEquals(480, MmsVideoTranscoder.targetHeight(1080, 500_000));
        assertEquals(320, MmsVideoTranscoder.targetHeight(1080, 150_000));
        assertEquals(144, MmsVideoTranscoder.targetHeight(1080, 149_999));
        assertEquals(240, MmsVideoTranscoder.targetHeight(240, 500_000));
        // Encoders need even dimensions.
        assertEquals(238, MmsVideoTranscoder.targetHeight(239, 500_000));
        assertEquals(2, MmsVideoTranscoder.targetHeight(1, 500_000));
    }

    @Test
    public void anOversizedResultShrinksTheNextAttemptWithHeadroom() {
        int next = MmsVideoTranscoder.nextVideoBitrate(200_000, BUDGET, 2L * BUDGET);
        assertEquals(80_000, next);
        assertTrue(next < 100_000);
    }

    @Test
    public void unreadableVideoFailsWithAnIoException() {
        Context context = RuntimeEnvironment.getApplication();
        File output = new File(context.getCacheDir(), "out.mp4");
        assertThrows(IOException.class, () -> new MmsVideoTranscoder()
                .encode(context, Uri.parse("content://missing/video"), output, BUDGET));
    }
}
