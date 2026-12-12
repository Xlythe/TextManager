package com.xlythe.sms;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.adapter.MessageAdapter;

/** Keeps the pinch gesture on the transcript while preserving ordinary message interactions. */
public final class MessageTextList extends RecyclerView {
    private static final String PREFS = "message_text";
    private static final String SCALE = "scale";
    static final float MIN_SCALE = 0.75f;
    static final float MAX_SCALE = 1.6f;

    private final int pinchThreshold;
    @Nullable private MessageAdapter textAdapter;
    private float scale;
    private float previousSpan;
    private boolean handlingPinch;

    public MessageTextList(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        pinchThreshold = 2 * ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void setTextAdapter(MessageAdapter adapter) {
        textAdapter = adapter;
        setAdapter(adapter);
        restoreTextScale();
    }

    void restoreTextScale() {
        scale = textScale(getContext());
        if (textAdapter != null) textAdapter.setMessageTextScale(scale);
    }

    static float textScale(Context context) {
        return clamp(preferences(context).getFloat(SCALE, 1f));
    }

    static void setTextScale(Context context, float value) {
        preferences(context).edit().putFloat(SCALE, clamp(value)).apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static float clamp(float scale) {
        return Float.isFinite(scale) ? Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale)) : 1f;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                handlingPinch = false;
                previousSpan = 0f;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (!handlingPinch && event.getPointerCount() == 2
                        && event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER
                        && event.getToolType(1) == MotionEvent.TOOL_TYPE_FINGER) previousSpan = span(event);
                else finishPinch();
                break;
            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() == 2 && previousSpan > 0f) zoom(event);
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                finishPinch();
                break;
            default:
                break;
        }
        return handlingPinch || super.dispatchTouchEvent(event);
    }

    private void zoom(MotionEvent event) {
        float span = span(event);
        if (span <= 0f) return;
        if (!handlingPinch) {
            if (Math.abs(span - previousSpan) < pinchThreshold) return;
            handlingPinch = true;
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            try {
                super.dispatchTouchEvent(cancel);
            } finally {
                cancel.recycle();
            }
            requestDisallowInterceptTouchEvent(true);
        }
        scale = clamp(scale * span / previousSpan);
        previousSpan = span;
        if (textAdapter != null) textAdapter.setMessageTextScale(scale);
    }

    private void finishPinch() {
        if (handlingPinch && previousSpan > 0f) {
            setTextScale(getContext(), scale);
            requestDisallowInterceptTouchEvent(false);
        }
        previousSpan = 0f;
    }

    private static float span(MotionEvent event) {
        return (float) Math.hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0));
    }
}
