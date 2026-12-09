package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import static java.util.concurrent.TimeUnit.MILLISECONDS;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.xlythe.sms.adapter.MessageAdapter;
import com.xlythe.sms.view.PhotoGridView;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.VideoAttachment;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

// A sent bubble for a message with one or more photos, in a phone-sized window. The photos are
// real PNGs, so Glide loads them as it would on a device.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
public class MessageBubblePhotosTest {
    // The application the bubble runs in.
    private final Application context = RuntimeEnvironment.getApplication();

    // The parts tapped open, in order.
    private final List<Attachment> opened = new ArrayList<>();

    // The messages whose tapped parts were opened, in order.
    private final List<Text> openedFrom = new ArrayList<>();

    // Hosts the bubble, as a conversation's list would.
    private ActivityController<AppCompatActivity> host;

    // The bubble's parent, as wide as the window.
    private FrameLayout list;

    @Before
    public void setUp() {
        host = Robolectric.buildActivity(AppCompatActivity.class);
        host.get().setTheme(R.style.AppTheme);
        host.setup();
        list = new FrameLayout(host.get());
        host.get().setContentView(list);
    }

    @After
    public void tearDown() {
        host.pause().stop().destroy();
    }

    @Test
    public void onePhotoStaysALonePhoto() {
        View bubble = bind(message(photo("one", Color.RED)), false);

        assertEquals(View.VISIBLE, bubble.findViewById(R.id.image).getVisibility());
        assertEquals(View.GONE, grid(bubble).getVisibility());
    }

    @Test
    public void twoPhotosSitSideBySide() {
        View bubble = bind(message(photo("one", Color.RED), photo("two", Color.BLUE)), false);
        PhotoGridView grid = grid(bubble);

        assertEquals(View.GONE, bubble.findViewById(R.id.image).getVisibility());
        assertEquals(View.VISIBLE, grid.getVisibility());
        assertEquals(2, grid.getChildCount());
        // Each as large as a lone photo, with room for both.
        assertEquals(2 * dp(133) + dp(2), grid.getWidth());
        Rect first = frame(grid, 0);
        Rect second = frame(grid, 1);
        assertSquare(first);
        assertEquals(first.width(), second.width());
        assertEquals(first.height(), second.height());
        assertEquals(first.top, second.top);
        assertEquals(first.right + dp(2), second.left);
        assertEquals(grid.getHeight(), first.height());
        awaitLoaded(grid, 0, 1);
    }

    @Test
    public void threePhotosAreOneLargeBesideTwoStacked() {
        PhotoGridView grid = grid(bind(message(
                photo("one", Color.RED), photo("two", Color.BLUE), photo("three", Color.GREEN)), false));

        assertEquals(3, grid.getChildCount());
        Rect large = frame(grid, 0);
        Rect upper = frame(grid, 1);
        Rect lower = frame(grid, 2);
        assertSquare(large);
        assertSquare(upper);
        assertSquare(lower);
        assertEquals(grid.getHeight(), large.height());
        assertEquals(large.right + dp(2), upper.left);
        assertEquals(upper.left, lower.left);
        assertEquals(upper.bottom + dp(2), lower.top);
        assertEquals(large.bottom, lower.bottom);
        assertEquals(grid.getWidth(), upper.right);
        assertTrue("the large one is larger", large.width() > 2 * upper.width());
        awaitLoaded(grid, 0, 1, 2);
    }

    @Test
    public void fourPhotosAreTwoByTwo() {
        PhotoGridView grid = grid(bind(message(photo("one", Color.RED), photo("two", Color.BLUE),
                photo("three", Color.GREEN), photo("four", Color.YELLOW)), false));

        assertEquals(4, grid.getChildCount());
        Rect side = frame(grid, 0);
        for (int i = 0; i < 4; i++) {
            Rect tile = frame(grid, i);
            assertSquare(tile);
            assertEquals(side.width(), tile.width());
            assertEquals((i % 2) * (side.width() + dp(2)), tile.left);
            assertEquals((i / 2) * (side.height() + dp(2)), tile.top);
            assertNull("no number with every photo shown", shownNumber(grid, i));
        }
        assertEquals(2 * side.height() + dp(2), grid.getHeight());
    }

    @Test
    public void sixPhotosShowFourWithTheNumberLeftOverOnTheLast() {
        List<Attachment> parts = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            parts.add(photo("photo" + i, Color.rgb(40 * i, 0, 0)));
        }
        Text text = message(parts.toArray(new Attachment[0]));
        PhotoGridView grid = grid(bind(text, false));

        assertEquals(4, grid.getChildCount());
        assertNull(shownNumber(grid, 2));
        assertEquals("+2", shownNumber(grid, 3));
        assertEquals("Show 2 more", grid.getChildAt(3).getContentDescription().toString());
        int collapsed = grid.getHeight();

        // The number shows the rest, two to a row, rather than opening the fourth.
        grid.getChildAt(3).performClick();
        settle();

        assertTrue(opened.isEmpty());
        assertEquals(6, grid.getChildCount());
        for (int i = 0; i < 6; i++) {
            assertNull(shownNumber(grid, i));
            assertSquare(frame(grid, i));
        }
        assertEquals(frame(grid, 3).bottom + dp(2), frame(grid, 5).top);
        assertTrue(grid.getHeight() > collapsed);

        grid.getChildAt(5).performClick();
        assertEquals(Collections.singletonList(parts.get(5)), opened);
        assertEquals(Collections.singletonList(text), openedFrom);
    }

    @Test
    public void bindingTheSameMessageAgainKeepsTheRestShown() {
        List<Attachment> parts = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            parts.add(photo("photo" + i, Color.rgb(0, 40 * i, 0)));
        }
        Text text = message(parts.toArray(new Attachment[0]));
        View bubble = bind(text, false);
        grid(bubble).getChildAt(3).performClick();
        settle();

        holder(bubble).setMessage(host.get(), text, false);
        settle();

        assertEquals(5, grid(bubble).getChildCount());
        // An odd last one takes its row alone.
        assertEquals(grid(bubble).getWidth(), frame(grid(bubble), 4).width());
    }

    @Test
    public void tappingAPhotoOpensThatPhoto() {
        Attachment second = photo("two", Color.BLUE);
        Text text = message(photo("one", Color.RED), second, photo("three", Color.GREEN));
        PhotoGridView grid = grid(bind(text, false));

        grid.getChildAt(1).performClick();

        assertEquals(Collections.singletonList(second), opened);
        assertEquals(Collections.singletonList(text), openedFrom);
    }

    @Test
    public void aVideoAmongThePhotosIsMarked() {
        PhotoGridView grid = grid(bind(message(photo("one", Color.RED),
                new VideoAttachment(png("clip", Color.BLUE))), false));

        assertEquals("Photo", grid.getChildAt(0).getContentDescription().toString());
        assertEquals("Video", grid.getChildAt(1).getContentDescription().toString());
        assertEquals(View.GONE, videoMark(grid, 0).getVisibility());
        assertEquals(View.VISIBLE, videoMark(grid, 1).getVisibility());
    }

    @Test
    public void aPhotoThatWontLoadKeepsItsPlaceAndIsMarked() {
        Attachment missing = new ImageAttachment(Uri.fromFile(new File(context.getCacheDir(), "missing.png")));
        PhotoGridView grid = grid(bind(message(
                photo("one", Color.RED), missing, photo("three", Color.GREEN)), false));

        await(() -> brokenMark(grid, 1).getVisibility() == View.VISIBLE);
        awaitLoaded(grid, 0, 2);
        assertEquals(View.GONE, brokenMark(grid, 0).getVisibility());
        assertEquals(View.GONE, brokenMark(grid, 2).getVisibility());
        assertEquals(frame(grid, 2).width(), frame(grid, 1).width());
        assertEquals(frame(grid, 2).height(), frame(grid, 1).height());

        // It still opens on a tap, as a lone photo that won't load does.
        grid.getChildAt(1).performClick();
        assertEquals(Collections.singletonList(missing), opened);
    }

    @Test
    public void theTextSitsUnderThePhotos() {
        View bubble = bind(message(photo("one", Color.RED), photo("two", Color.BLUE)), false);

        View text = bubble.findViewById(R.id.frame);
        assertEquals(View.VISIBLE, text.getVisibility());
        assertEquals("the view from here", ((TextView) bubble.findViewById(R.id.message)).getText().toString());
        assertTrue("the text is under the photos", top(text) >= top(grid(bubble)) + grid(bubble).getHeight());
    }

    @Test
    @Config(minSdk = 26) // Robolectric draws real pixels from API 26.
    public void aSelectedMessageTintsEveryPhoto() {
        Text text = message(photo("one", Color.RED), photo("two", Color.RED), photo("three", Color.RED));
        View bubble = bind(text, true);
        awaitLoaded(grid(bubble), 0, 1, 2);

        // Darkened as a selected lone photo is.
        for (int i = 0; i < 3; i++) {
            assertTrue("tile " + i + " is darkened", Color.red(middle(grid(bubble), i)) < 200);
        }

        holder(bubble).setMessage(host.get(), text, false);
        settle();
        for (int i = 0; i < 3; i++) {
            assertEquals(Color.RED, middle(grid(bubble), i));
        }
    }

    @Test
    @Config(qualifiers = "w300dp-h640dp")
    public void aNarrowWindowShrinksThePhotosToFit() {
        View bubble = bind(message(photo("one", Color.RED), photo("two", Color.BLUE)), false);
        PhotoGridView grid = grid(bubble);

        assertTrue("narrower than in a phone", grid.getWidth() < 2 * dp(133) + dp(2));
        int[] at = new int[2];
        grid.getLocationInWindow(at);
        assertTrue("inside the window", at[0] + grid.getWidth() <= list.getWidth());
        assertSquare(frame(grid, 0));
        assertEquals(frame(grid, 0).width(), frame(grid, 1).width());
    }

    @Test
    public void everyAttachmentBubbleHasAPhotoGrid() {
        int[] layouts = {
                R.layout.left_attachment_single, R.layout.left_attachment_top,
                R.layout.left_attachment_middle, R.layout.left_attachment_bottom,
                R.layout.right_attachment_single, R.layout.right_attachment_top,
                R.layout.right_attachment_middle, R.layout.right_attachment_bottom};
        for (int layout : layouts) {
            View bubble = LayoutInflater.from(host.get()).inflate(layout, list, false);
            View grid = bubble.findViewById(R.id.photo_grid);
            assertTrue(grid instanceof PhotoGridView);
            // In the same frame as the lone photo, so it takes the same place.
            assertEquals(bubble.findViewById(R.id.image).getParent(), grid.getParent());
        }
    }

    /** Inflates a sent bubble, binds the message to it, and lets it lay out. */
    private View bind(Text text, boolean selected) {
        list.removeAllViews();
        View bubble = LayoutInflater.from(host.get()).inflate(R.layout.right_attachment_single, list, false);
        MessageAdapter.AttachmentViewHolder holder = new MessageAdapter.AttachmentViewHolder(bubble, new Opener());
        bubble.setTag(holder);
        list.addView(bubble);
        holder.setMessage(host.get(), text, selected);
        settle();
        return bubble;
    }

    private static MessageAdapter.AttachmentViewHolder holder(View bubble) {
        return (MessageAdapter.AttachmentViewHolder) bubble.getTag();
    }

    private static PhotoGridView grid(View bubble) {
        return bubble.findViewById(R.id.photo_grid);
    }

    /** A sent message with these parts and a line of text. */
    private static Text message(Attachment... parts) {
        Text.DebugBuilder builder = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123");
        for (Attachment part : parts) {
            builder.addAttachment(part);
        }
        return builder.message("the view from here").build();
    }

    private Attachment photo(String name, int color) {
        return new ImageAttachment(png(name, color));
    }

    /** Writes a small PNG of one colour to the cache, for Glide to load. */
    private Uri png(String name, int color) {
        File file = new File(context.getCacheDir(), name + ".png");
        Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        try (OutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return Uri.fromFile(file);
    }

    /** A tile's place in the grid. */
    private static Rect frame(PhotoGridView grid, int index) {
        View tile = grid.getChildAt(index);
        return new Rect(tile.getLeft(), tile.getTop(), tile.getRight(), tile.getBottom());
    }

    /** The number a tile shows, or null if it shows none. */
    private static String shownNumber(PhotoGridView grid, int index) {
        ViewGroup tile = (ViewGroup) grid.getChildAt(index);
        for (int i = 0; i < tile.getChildCount(); i++) {
            View child = tile.getChildAt(i);
            if (child instanceof TextView && child.getVisibility() == View.VISIBLE) {
                return ((TextView) child).getText().toString();
            }
        }
        return null;
    }

    /** A tile's picture, under its marks. */
    private static ImageView photoView(PhotoGridView grid, int index) {
        return (ImageView) ((ViewGroup) grid.getChildAt(index)).getChildAt(0);
    }

    /** The colour a tile draws at its middle. */
    private static int middle(PhotoGridView grid, int index) {
        View tile = grid.getChildAt(index);
        Bitmap bitmap = Bitmap.createBitmap(tile.getWidth(), tile.getHeight(), Bitmap.Config.ARGB_8888);
        tile.draw(new Canvas(bitmap));
        return bitmap.getPixel(tile.getWidth() / 2, tile.getHeight() / 2);
    }

    private static View videoMark(PhotoGridView grid, int index) {
        return ((ViewGroup) grid.getChildAt(index)).getChildAt(1);
    }

    private static View brokenMark(PhotoGridView grid, int index) {
        return ((ViewGroup) grid.getChildAt(index)).getChildAt(2);
    }

    private void awaitLoaded(PhotoGridView grid, int... indices) {
        for (int index : indices) {
            // Past the loading colour, a 2x2 fill, to the picture itself.
            await(() -> photoView(grid, index).getDrawable() != null
                    && photoView(grid, index).getDrawable().getIntrinsicWidth() > 2);
        }
    }

    private static int top(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1];
    }

    private static void assertSquare(Rect frame) {
        assertTrue("a tile", frame.width() > 0);
        assertEquals(frame.width(), frame.height());
    }

    private int dp(int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** Runs frames until nothing is waiting on the main thread. */
    private static void settle() {
        for (int i = 0; i < 5; i++) {
            ShadowLooper.idleMainLooper(16, MILLISECONDS);
        }
    }

    /** Runs frames until the condition holds, for Glide's loads off the main thread. */
    private static void await(BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + Duration.ofSeconds(5).toMillis();
        while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(16, MILLISECONDS);
            Thread.yield();
        }
        assertTrue("timed out", condition.getAsBoolean());
    }

    /** Records the parts the bubble asks to open. */
    private final class Opener implements MessageAdapter.OnClickListener {
        @Override
        public void onItemClicked(Text text) {}

        @Override
        public boolean onItemLongClicked(Text text, View... lifted) {
            return false;
        }

        @Override
        public void onAttachmentClicked(Text text) {}

        @Override
        public void onAttachmentClicked(Text text, Attachment attachment) {
            openedFrom.add(text);
            opened.add(attachment);
        }

        @Override
        public void onShareClicked(Text text) {}
    }
}
