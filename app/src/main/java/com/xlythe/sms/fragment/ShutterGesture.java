package com.xlythe.sms.fragment;

import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;

/**
 * Turns touches on the chat camera's shutter into a tap or a hold. A press let go before the
 * long-press timeout is a tap, delivered as a click so that accessibility services can take a
 * picture too. A press still down at the timeout starts a hold, which ends when the finger lifts,
 * slides off the button, or the gesture is cancelled.
 */
final class ShutterGesture implements View.OnTouchListener {
    /** Hears the holds. Taps arrive at the view's click listener. */
    interface Callback {
        @MainThread
        void onHoldStarted();

        @MainThread
        void onHoldEnded();
    }

    /** Starts the hold once the press has lasted the long-press timeout. */
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    /** Hears the holds. */
    private final Callback mCallback;
    /** How long a press lasts before it is a hold, in milliseconds. */
    private final long mLongPressTimeout;
    /** Whether a press is under way. */
    private boolean mPressed;
    /** Whether the press under way has become a hold. */
    private boolean mHolding;
    /** Turns the press under way into a hold. */
    private final Runnable mStartHold;

    ShutterGesture(@NonNull Callback callback, long longPressTimeout) {
        mCallback = callback;
        mLongPressTimeout = longPressTimeout;
        mStartHold = () -> {
            mHolding = true;
            callback.onHoldStarted();
        };
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mPressed = true;
                mHolding = false;
                view.setPressed(true);
                mHandler.postDelayed(mStartHold, mLongPressTimeout);
                break;
            case MotionEvent.ACTION_MOVE:
                if (mPressed && !isInside(view, event)) {
                    finish(view, false);
                }
                break;
            case MotionEvent.ACTION_UP:
                if (mPressed) {
                    finish(view, true);
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                if (mPressed) {
                    finish(view, false);
                }
                break;
            default:
                break;
        }
        return true;
    }

    /** Ends the press: a hold ends, and a press let go before it became a hold clicks. */
    private void finish(View view, boolean lifted) {
        mHandler.removeCallbacks(mStartHold);
        mPressed = false;
        view.setPressed(false);
        if (mHolding) {
            mHolding = false;
            mCallback.onHoldEnded();
        } else if (lifted) {
            view.performClick();
        }
    }

    private static boolean isInside(View view, MotionEvent event) {
        return event.getX() >= 0 && event.getX() <= view.getWidth()
                && event.getY() >= 0 && event.getY() <= view.getHeight();
    }
}
