package com.xlythe.sms.voice;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.xlythe.sms.R;

import java.util.Arrays;

/** A rolling trace of the microphone's measured peak amplitude. */
public final class VoiceWaveform extends View {
    private final float[] samples = new float[64];
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);

    public VoiceWaveform(Context context, AttributeSet attrs) {
        super(context, attrs);
        ink.setColor(ContextCompat.getColor(context, R.color.scheme_primary));
        ink.setStrokeCap(Paint.Cap.ROUND);
    }

    void append(int peak) {
        System.arraycopy(samples, 1, samples, 0, samples.length - 1);
        samples[samples.length - 1] = (float) Math.sqrt(peak / 32767.0);
        invalidate();
    }

    void clear() { Arrays.fill(samples, 0f); invalidate(); }
    float[] levels() { return samples.clone(); }
    void restore(float[] levels) {
        if (levels != null && levels.length == samples.length) {
            System.arraycopy(levels, 0, samples, 0, levels.length);
            invalidate();
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float step = 4 * density;
        float center = getHeight() * .5f;
        ink.setStrokeWidth(2 * density);
        for (int i = samples.length - 1; i >= 0; i--) {
            float x = getWidth() - density - (samples.length - 1 - i) * step;
            if (x < 0) break;
            float height = Math.max(.5f, samples[i] * (center - density));
            canvas.drawLine(x, center - height, x, center + height, ink);
        }
    }
}
