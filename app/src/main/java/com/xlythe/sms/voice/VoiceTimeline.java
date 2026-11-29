package com.xlythe.sms.voice;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import androidx.appcompat.widget.AppCompatSeekBar;

/** Native seeking and accessibility, with a timeline drawn from the clip's amplitude envelope. */
public final class VoiceTimeline extends AppCompatSeekBar {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] peaks;

    public VoiceTimeline(Context context, AttributeSet attrs) {
        super(context, attrs);
        ink.setStrokeCap(Paint.Cap.ROUND);
        setPadding(0, 0, 0, 0);
        setSplitTrack(false);
    }

    void setPeaks(float[] peaks) {
        this.peaks = peaks;
        invalidate();
    }

    @Override protected synchronized void onDraw(Canvas canvas) {
        float dp = getResources().getDisplayMetrics().density;
        float width = getWidth() - 4 * dp;
        if (width <= 0) return;
        int bars = Math.max(2, Math.round(width / (4 * dp)));
        float progress = getProgress() / (float) Math.max(1, getMax());
        boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float center = getHeight() / 2f;
        ink.setStrokeWidth(2.4f * dp);
        for (int i = 0; i < bars; i++) {
            float fraction = i / (float) (bars - 1);
            float x = 2 * dp + (rtl ? 1 - fraction : fraction) * width;
            float level = peaks == null ? 0 : peaks[Math.round(fraction * (peaks.length - 1))];
            float height = dp * (1 + 9 * (float) Math.sqrt(level));
            ink.setColor(fraction < progress ? 0xff00695c : 0xff7eaaa3);
            canvas.drawLine(x, center - height, x, center + height, ink);
        }
        if (progress > 0) {
            ink.setColor(0xff00695c);
            float x = 2 * dp + (rtl ? 1 - progress : progress) * width;
            canvas.drawCircle(x, center, 3 * dp, ink);
        }
    }
}
