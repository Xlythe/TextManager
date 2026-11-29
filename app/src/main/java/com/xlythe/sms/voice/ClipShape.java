package com.xlythe.sms.voice;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** A small amplitude envelope decoded from the attachment, independent of microphone permissions. */
final class ClipShape {
    final int duration;
    final float[] peaks;

    private ClipShape(int duration, float[] peaks) {
        this.duration = duration;
        this.peaks = peaks;
    }

    static ClipShape read(Context context, Uri uri) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(context, uri, null);
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat track = extractor.getTrackFormat(i);
                String mime = track.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("audio/")) continue;
                long us = track.containsKey(MediaFormat.KEY_DURATION) ? track.getLong(MediaFormat.KEY_DURATION) : 0;
                int duration = (int) Math.min(Integer.MAX_VALUE, us / 1000);
                // Long imported recordings keep their timeline without decoding the entire file.
                if (duration <= 0 || duration > 180_000) return new ClipShape(duration, null);
                extractor.selectTrack(i);
                MediaCodec codec = MediaCodec.createDecoderByType(mime);
                try {
                    codec.configure(track, null, null, 0);
                    codec.start();
                    return new ClipShape(duration, decode(extractor, codec, us));
                } finally {
                    codec.release();
                }
            }
            throw new IOException("No audio track");
        } finally {
            extractor.release();
        }
    }

    private static float[] decode(MediaExtractor extractor, MediaCodec codec, long durationUs) {
        float[] peaks = new float[64];
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean ended = false;
        int encoding = AudioFormat.ENCODING_PCM_16BIT;
        int channels = 1;
        int sampleRate = 8000;
        long deadline = SystemClock.elapsedRealtime() + 6000;
        while (!Thread.currentThread().isInterrupted() && SystemClock.elapsedRealtime() < deadline) {
            if (!ended) {
                int input = codec.dequeueInputBuffer(2000);
                if (input >= 0) {
                    ByteBuffer buffer = codec.getInputBuffer(input);
                    int size = extractor.readSampleData(buffer, 0);
                    ended = size < 0;
                    codec.queueInputBuffer(input, 0, Math.max(0, size), ended ? 0 : extractor.getSampleTime(),
                            ended ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                    if (!ended) extractor.advance();
                }
            }
            int output = codec.dequeueOutputBuffer(info, 2000);
            if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat format = codec.getOutputFormat();
                channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING);
            } else if (output >= 0) {
                ByteBuffer data = codec.getOutputBuffer(output);
                if (data != null && info.size > 0) {
                    data.order(ByteOrder.nativeOrder());
                    boolean floats = encoding == AudioFormat.ENCODING_PCM_FLOAT;
                    if (!floats && encoding != AudioFormat.ENCODING_PCM_16BIT) return null;
                    int bytes = floats ? 4 : 2;
                    for (int offset = 0; offset + bytes <= info.size; offset += bytes) {
                        long time = info.presentationTimeUs + 1_000_000L * (offset / bytes / channels) / sampleRate;
                        int bin = (int) Math.min(peaks.length - 1, Math.max(0, time) * peaks.length / durationUs);
                        float value = floats ? data.getFloat(info.offset + offset) : data.getShort(info.offset + offset) / 32768f;
                        peaks[bin] = Math.max(peaks[bin], Math.min(1f, Math.abs(value)));
                    }
                }
                codec.releaseOutputBuffer(output, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return peaks;
            }
        }
        return null;
    }
}
