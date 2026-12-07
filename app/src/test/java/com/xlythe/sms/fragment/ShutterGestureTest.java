package com.xlythe.sms.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.app.Application;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.time.Duration;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ShutterGestureTest {
    private static final long LONG_PRESS = 500;

    private View mShutter;
    private ShutterGesture mGesture;
    private int mClicks;
    private int mHoldsStarted;
    private int mHoldsEnded;

    @Before
    public void setUp() {
        mShutter = new View(RuntimeEnvironment.getApplication());
        mShutter.layout(0, 0, 100, 100);
        mShutter.setOnClickListener(v -> mClicks++);
        mGesture = new ShutterGesture(new ShutterGesture.Callback() {
            @Override
            public void onHoldStarted() {
                mHoldsStarted++;
            }

            @Override
            public void onHoldEnded() {
                mHoldsEnded++;
            }
        }, LONG_PRESS);
    }

    @Test
    public void aShortPressClicks() {
        touch(MotionEvent.ACTION_DOWN, 50, 50);
        advance(LONG_PRESS / 2);
        touch(MotionEvent.ACTION_UP, 50, 50);
        advance(LONG_PRESS);
        assertEquals(1, mClicks);
        assertEquals(0, mHoldsStarted);
        assertEquals(0, mHoldsEnded);
    }

    @Test
    public void aLongPressHoldsUntilLetGo() {
        touch(MotionEvent.ACTION_DOWN, 50, 50);
        advance(LONG_PRESS);
        assertEquals(1, mHoldsStarted);
        assertEquals(0, mHoldsEnded);
        touch(MotionEvent.ACTION_UP, 50, 50);
        assertEquals(1, mHoldsEnded);
        assertEquals(0, mClicks);
        assertFalse(mShutter.isPressed());
    }

    @Test
    public void slidingOffEndsTheHold() {
        touch(MotionEvent.ACTION_DOWN, 50, 50);
        advance(LONG_PRESS);
        touch(MotionEvent.ACTION_MOVE, 150, 50);
        assertEquals(1, mHoldsEnded);
        touch(MotionEvent.ACTION_UP, 150, 50);
        assertEquals(1, mHoldsEnded);
        assertEquals(0, mClicks);
    }

    @Test
    public void aCancelledPressDoesNothing() {
        touch(MotionEvent.ACTION_DOWN, 50, 50);
        touch(MotionEvent.ACTION_CANCEL, 50, 50);
        advance(LONG_PRESS);
        assertEquals(0, mClicks);
        assertEquals(0, mHoldsStarted);
    }

    @Test
    public void aCancelledHoldEnds() {
        touch(MotionEvent.ACTION_DOWN, 50, 50);
        advance(LONG_PRESS);
        touch(MotionEvent.ACTION_CANCEL, 50, 50);
        assertEquals(1, mHoldsStarted);
        assertEquals(1, mHoldsEnded);
    }

    private void touch(int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        mGesture.onTouch(mShutter, event);
        event.recycle();
    }

    private static void advance(long millis) {
        ShadowLooper looper = org.robolectric.Shadows.shadowOf(Looper.getMainLooper());
        looper.idleFor(Duration.ofMillis(millis));
    }
}
