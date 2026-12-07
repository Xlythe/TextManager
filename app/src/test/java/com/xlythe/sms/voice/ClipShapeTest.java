package com.xlythe.sms.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaFormat;
import android.net.Uri;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowMediaCodec;
import org.robolectric.shadows.ShadowMediaExtractor;
import org.robolectric.shadows.util.DataSource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
public class ClipShapeTest {
    // The clip each test registers with the fake extractor and then reads.
    private static final Uri CLIP = Uri.parse("content://test/clip");

    // Raw samples, so the fake decoder can pass them through unchanged.
    private static final String PCM = "audio/raw";

    // Opens the clip's data source.
    private final Context context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        ShadowMediaExtractor.reset();
        ShadowMediaCodec.clearCodecs();
        // A pass-through decoder: the samples are already PCM.
        ShadowMediaCodec.addDecoder(PCM, new ShadowMediaCodec.CodecConfig(1024, 1024, (in, out) -> out.put(in)));
    }

    @After
    public void tearDown() {
        ShadowMediaExtractor.reset();
        ShadowMediaCodec.clearCodecs();
    }

    @Test
    public void shortClipsGetTheirPeaksAndDuration() throws IOException {
        ByteBuffer samples = ByteBuffer.allocate(4000).order(ByteOrder.nativeOrder());
        while (samples.hasRemaining()) samples.putShort((short) 16384);
        addTrack(pcm(2_000_000L), samples.array());

        ClipShape shape = ClipShape.read(context, CLIP);

        assertEquals(2000, shape.duration);
        assertNotNull(shape.peaks);
        assertEquals(64, shape.peaks.length);
        assertEquals(0.5f, max(shape.peaks), 0.001f);
    }

    @Test
    public void floatSamplesAreReadAsIs() throws IOException {
        ByteBuffer samples = ByteBuffer.allocate(4000).order(ByteOrder.nativeOrder());
        while (samples.hasRemaining()) samples.putFloat(-0.25f);
        MediaFormat format = pcm(2_000_000L);
        format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT);
        addTrack(format, samples.array());

        ClipShape shape = ClipShape.read(context, CLIP);

        assertEquals(0.25f, max(shape.peaks), 0.001f);
    }

    @Test
    public void unsupportedSampleFormatsKeepTheDurationWithoutPeaks() throws IOException {
        MediaFormat format = pcm(2_000_000L);
        format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_8BIT);
        addTrack(format, new byte[4000]);

        ClipShape shape = ClipShape.read(context, CLIP);

        assertEquals(2000, shape.duration);
        assertNull(shape.peaks);
    }

    @Test
    public void longRecordingsAreNotDecoded() throws IOException {
        addTrack(pcm(200_000_000L), new byte[4000]);

        ClipShape shape = ClipShape.read(context, CLIP);

        assertEquals(200_000, shape.duration);
        assertNull(shape.peaks);
    }

    @Test
    public void filesWithoutAudioAreRejected() {
        addTrack(MediaFormat.createVideoFormat("video/avc", 640, 480), new byte[16]);

        assertThrows(IOException.class, () -> ClipShape.read(context, CLIP));
    }

    private static MediaFormat pcm(long durationUs) {
        MediaFormat format = MediaFormat.createAudioFormat(PCM, 8000, 1);
        format.setLong(MediaFormat.KEY_DURATION, durationUs);
        return format;
    }

    private void addTrack(MediaFormat format, byte[] samples) {
        ShadowMediaExtractor.addTrack(DataSource.toDataSource(context, CLIP, (Map<String, String>) null), format, samples);
    }

    private static float max(float[] values) {
        float max = 0;
        for (float value : values) max = Math.max(max, value);
        return max;
    }
}
