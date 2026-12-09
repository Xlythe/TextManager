package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.fragment.StickerFragment;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowDialog;

import java.time.Duration;

/**
 * A long-press on a built-in sticker shows it bigger over the sticker grid, in the panel rather than
 * in a dialog, until the finger lifts.
 */
@RunWith(RobolectricTestRunner.class)
public class StickerPreviewTest {
    // The sticker tab, showing the built-in stickers.
    private View tab;

    @Before
    public void setUp() {
        // No sticker manager is installed, so the built-in stickers show.
        StickerPanel.reset();
        FragmentActivity activity = Robolectric.buildActivity(FragmentActivity.class).setup().get();
        activity.setTheme(R.style.AppTheme);
        FrameLayout container = new FrameLayout(activity);
        container.setId(View.generateViewId());
        activity.setContentView(container);
        StickerFragment fragment = StickerFragment.newInstance(null);
        activity.getSupportFragmentManager().beginTransaction().add(container.getId(), fragment).commitNow();
        idle();
        tab = fragment.requireView();
    }

    @After
    public void tearDown() {
        StickerPanel.reset();
    }

    @Test
    public void holdingAStickerShowsItBiggerUntilTheFingerLifts() {
        View sticker = sticker(0);

        press(sticker, MotionEvent.ACTION_DOWN);
        idleFor(ViewConfiguration.getLongPressTimeout() + 100);

        assertNull("No dialog", ShadowDialog.getLatestDialog());
        View preview = tab.findViewById(R.id.sticker_preview);
        assertEquals(View.VISIBLE, preview.getVisibility());
        ImageView image = tab.findViewById(R.id.sticker_preview_image);
        assertNotNull(image.getDrawable());

        press(sticker, MotionEvent.ACTION_UP);
        idleFor(500);

        assertEquals(View.GONE, preview.getVisibility());
    }

    @Test
    public void tappingThePreviewClosesIt() {
        sticker(0).performLongClick();
        idle();
        View preview = tab.findViewById(R.id.sticker_preview);
        assertEquals(View.VISIBLE, preview.getVisibility());

        preview.performClick();
        idleFor(500);

        assertEquals(View.GONE, preview.getVisibility());
    }

    private View sticker(int position) {
        RecyclerView grid = tab.findViewById(R.id.content);
        RecyclerView.ViewHolder holder = grid.findViewHolderForAdapterPosition(position);
        assertNotNull("The sticker grid isn't laid out", holder);
        return holder.itemView;
    }

    /** Touches the middle of a sticker, as a finger would, through the grid that holds it. */
    private void press(View sticker, int action) {
        RecyclerView grid = tab.findViewById(R.id.content);
        float x = sticker.getLeft() + sticker.getWidth() / 2f;
        float y = sticker.getTop() + sticker.getHeight() / 2f;
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        grid.dispatchTouchEvent(event);
        event.recycle();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void idleFor(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }
}
