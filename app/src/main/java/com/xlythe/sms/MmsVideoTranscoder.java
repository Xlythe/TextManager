package com.xlythe.sms;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import androidx.annotation.OptIn;
import androidx.annotation.VisibleForTesting;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.Presentation;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.transformer.AudioEncoderSettings;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.DefaultDecoderFactory;
import androidx.media3.transformer.ExoPlayerAssetLoader;
import androidx.media3.transformer.InAppMp4Muxer;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.VideoEncoderSettings;

import com.xlythe.textmanager.text.MmsVideoEncoder;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Export the whole clip, including its audio, to a handset-compatible AVC/AAC MP4. */
@OptIn(markerClass = UnstableApi.class)
final class MmsVideoTranscoder implements MmsVideoEncoder {
    // Tags the size each encode produced against its budget.
    private static final String TAG = "MmsVideoTranscoder";

    @Override public void encode(Context context, Uri source, File output, int maxBytes) throws IOException {
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        long duration;
        boolean audio;
        int height;
        try {
            metadata.setDataSource(context, source);
            duration = Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            audio = "yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
            String rotation = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            boolean sideways = "90".equals(rotation) || "270".equals(rotation);
            height = Integer.parseInt(metadata.extractMetadata(sideways ? MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
                    : MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
        } catch (RuntimeException badFile) {
            throw new IOException("Cannot read the video duration or dimensions", badFile);
        } finally { metadata.release(); }
        if (duration <= 0 || height <= 0) throw new IOException("Invalid video duration or dimensions");
        int audioRate = audioBitrate(maxBytes, duration, audio);
        int videoRate = videoBitrate(maxBytes, duration, audioRate);
        boolean softwareDecoder = false;
        for (int attempt = 0; attempt < 3 && videoRate >= 16000; attempt++) {
            int evenHeight = targetHeight(height, videoRate);
            try {
                export(context, source, output, evenHeight, videoRate, audioRate, softwareDecoder);
            } catch (IOException failed) {
                if (softwareDecoder || !(failed.getCause() instanceof ExportException)) throw failed;
                int code = ((ExportException) failed.getCause()).errorCode;
                if (code != ExportException.ERROR_CODE_DECODING_FAILED
                        && code != ExportException.ERROR_CODE_DECODER_INIT_FAILED) throw failed;
                softwareDecoder = true;
                export(context, source, output, evenHeight, videoRate, audioRate, true);
            }
            long size = output.length();
            Log.d(TAG, "Encoded " + size + " bytes for a " + maxBytes
                    + "-byte budget at " + videoRate + " video bits/s and " + audioRate + " audio bits/s");
            if (size > 0 && size <= maxBytes) return;
            if (size <= 0) throw new IOException("Encoder produced an empty video");
            videoRate = nextVideoBitrate(videoRate, maxBytes, size);
        }
        throw new IOException("The complete video cannot fit in this MMS");
    }

    /** Audio takes a fifth of the budget, kept between intelligible voice and full-quality music. */
    @VisibleForTesting
    static int audioBitrate(int maxBytes, long durationMs, boolean hasAudio) {
        return hasAudio ? (int) Math.max(16000, Math.min(64000, bitsPerSecond(maxBytes, durationMs) / 5)) : 0;
    }

    @VisibleForTesting
    static int videoBitrate(int maxBytes, long durationMs, int audioRate) {
        return (int) Math.min(4_000_000L, bitsPerSecond(maxBytes, durationMs) - audioRate);
    }

    /** Lower bitrates get smaller frames, never larger than the source and always even, as encoders need. */
    @VisibleForTesting
    static int targetHeight(int sourceHeight, int videoRate) {
        int height = Math.min(sourceHeight, videoRate >= 500_000 ? 480 : videoRate >= 150_000 ? 320 : 144);
        return Math.max(2, height & ~1);
    }

    /** Scales an oversized attempt down to the budget, with headroom for the encoder overshooting again. */
    @VisibleForTesting
    static int nextVideoBitrate(int videoRate, int maxBytes, long encodedBytes) {
        return (int) (videoRate * (maxBytes / (double) encodedBytes) * 0.80);
    }

    private static long bitsPerSecond(int maxBytes, long durationMs) {
        // Leave room for MP4 tables and encoder bitrate variation; measure the actual result on every pass.
        return (long) (maxBytes * 0.90 * 8000 / durationMs);
    }

    private static void export(Context context, Uri source, File output, int height, int videoRate, int audioRate, boolean softwareDecoder)
            throws IOException {
        HandlerThread thread = new HandlerThread("MMS video export");
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Transformer> active = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            handler.post(() -> {
                try {
                    DefaultEncoderFactory.Builder encoders = new DefaultEncoderFactory.Builder(context)
                            .setRequestedVideoEncoderSettings(new VideoEncoderSettings.Builder().setBitrate(videoRate).build());
                    if (audioRate > 0) encoders.setRequestedAudioEncoderSettings(
                            new AudioEncoderSettings.Builder().setBitrate(audioRate).build());
                    // MMS is delivered as a complete file. Streamable MP4 reserves more header space than many carrier budgets.
                    Transformer.Builder builder = new Transformer.Builder(context).setMuxerFactory(
                            new InAppMp4Muxer.Factory().setAttemptStreamableOutputEnabled(false));
                    if (softwareDecoder) {
                        DefaultDecoderFactory decoders = new DefaultDecoderFactory.Builder(context)
                                .setMediaCodecSelector(MediaCodecSelector.PREFER_SOFTWARE).setEnableDecoderFallback(true).build();
                        builder.setAssetLoaderFactory(new ExoPlayerAssetLoader.Factory(context, decoders, Clock.DEFAULT));
                    }
                    Transformer exporter = builder
                            .setLooper(thread.getLooper()).setEncoderFactory(encoders.build())
                            .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                            .addListener(new Transformer.Listener() {
                                @Override public void onCompleted(Composition c, ExportResult r) { done.countDown(); }
                                @Override public void onError(Composition c, ExportResult r, ExportException e) {
                                    failure.set(e);
                                    done.countDown();
                                }
                            }).build();
                    active.set(exporter);
                    EditedMediaItem clip = new EditedMediaItem.Builder(MediaItem.fromUri(source))
                            .setEffects(new Effects(Collections.emptyList(), Collections.singletonList(
                                    Presentation.createForHeight(height)))).build();
                    exporter.start(clip, output.getAbsolutePath());
                } catch (RuntimeException e) { failure.set(e); done.countDown(); }
            });
            if (!done.await(2, TimeUnit.MINUTES)) throw new IOException("MMS video export timed out");
            if (failure.get() != null) throw new IOException("MMS video export failed", failure.get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("MMS video export interrupted", e);
        } finally {
            handler.post(() -> {
                try { if (active.get() != null && done.getCount() != 0) active.get().cancel(); }
                finally { thread.quitSafely(); }
            });
        }
    }
}
