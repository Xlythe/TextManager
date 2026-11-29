package com.xlythe.sms.voice;

import android.content.Context;
import android.net.Uri;
import android.text.format.DateUtils;
import android.util.AttributeSet;
import android.util.LruCache;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import com.xlythe.sms.R;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** The in-thread player for a single voice attachment. */
public final class VoiceMessageView extends LinearLayout {
    private static final ExecutorService DECODER = Executors.newSingleThreadExecutor();
    private static final LruCache<Uri, ClipShape> SHAPES = new LruCache<>(64);
    private final VoiceNoteButton transport;
    private final VoiceTimeline timeline;
    private final TextView time;
    private Uri source;
    private Future<?> analysis;
    private int duration;
    private int position;
    private int displayedSecond = -1;
    private int displayedDuration = -1;

    public VoiceMessageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        inflate(context, R.layout.voice_message_controls, this);
        transport = findViewById(R.id.voice_transport);
        timeline = findViewById(R.id.voice_timeline);
        time = findViewById(R.id.voice_time);
        transport.row = this;
        timeline.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser) {
                    position = value;
                    showTime();
                    transport.seek(value);
                }
            }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { }
        });
        render(0, 0);
    }

    @Override public void setOnLongClickListener(OnLongClickListener listener) {
        super.setOnLongClickListener(listener);
        if (transport != null) transport.setOnLongClickListener(listener);
    }

    public void bind(Uri uri) {
        if (!Objects.equals(source, uri)) {
            cancelAnalysis();
            source = uri;
            duration = 0;
            position = 0;
            timeline.setPeaks(null);
            transport.bind(uri);
            render(0, 0);
            if (isAttachedToWindow()) loadShape();
        }
        transport.setEnabled(uri != null);
    }

    private void loadShape() {
        Uri uri = source;
        if (uri == null) return;
        ClipShape cached = SHAPES.get(uri);
        if (cached != null) {
            apply(cached);
            return;
        }
        Context context = getContext().getApplicationContext();
        analysis = DECODER.submit(() -> {
            try {
                ClipShape shape = ClipShape.read(context, uri);
                if (Thread.currentThread().isInterrupted()) return;
                SHAPES.put(uri, shape);
                post(() -> { if (uri.equals(source) && isAttachedToWindow()) apply(shape); });
            } catch (IOException | RuntimeException ignored) {
                // A provider can lose its grant or supply an unsupported codec. Playback handles its own errors.
            }
        });
    }

    private void apply(ClipShape shape) {
        timeline.setPeaks(shape.peaks);
        render(position, shape.duration);
    }

    void render(int current, int length) {
        if (length > 0) duration = length;
        position = current;
        timeline.setEnabled(duration > 0 && source != null);
        timeline.setMax(Math.max(1, duration));
        timeline.setProgress(current);
        showTime();
    }

    private void showTime() {
        int second = position / 1000;
        if (second == displayedSecond && duration == displayedDuration) return;
        displayedSecond = second;
        displayedDuration = duration;
        String total = DateUtils.formatElapsedTime(duration / 1000);
        String elapsed = DateUtils.formatElapsedTime(second);
        time.setText(duration == 0 ? "–:––" : getResources().getString(R.string.voice_times, elapsed, total));
    }

    int position() { return position; }

    private void cancelAnalysis() {
        if (analysis != null) analysis.cancel(true);
        analysis = null;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        loadShape();
    }

    @Override protected void onDetachedFromWindow() {
        cancelAnalysis();
        super.onDetachedFromWindow();
    }
}
