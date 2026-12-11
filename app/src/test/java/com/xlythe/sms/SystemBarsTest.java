package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.util.SystemBars;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.TimeUnit;

/** The screens draw under the system bars while keeping interactive content clear of them. */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 30)
public class SystemBarsTest {
    // The status bar's height, in pixels.
    private static final int STATUS_BAR = 63;
    // The navigation bar's height, or its width along a side, in pixels.
    private static final int NAVIGATION_BAR = 126;
    // How far a display cutout reaches in from a side, as on a phone in landscape, in pixels.
    private static final int CUTOUT = 128;
    // The padding each test row's own layout gives it on both sides, in pixels.
    private static final int ROW_PADDING = 42;
    // How many rows the test list holds: more than fit on the screen at once.
    private static final int ROWS = 30;

    // The application the screens run in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        if (Build.VERSION.SDK_INT >= 30) {
            TelephonyTestSetup.install(context);
        }
    }

    @Test
    @Config(sdk = {24, 29, 34})
    public void olderAndroidDrawsBehindTheBarsWithReadableNavigationIcons() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Window window = controller.get().getWindow();
            SystemBars.enableOnOlderAndroid(window, Color.WHITE);
            assertEquals(Color.TRANSPARENT, window.getStatusBarColor());
            assertEquals(Build.VERSION.SDK_INT < 26 ? 0x99000000 : Color.TRANSPARENT,
                    window.getNavigationBarColor());
            assertEquals(Build.VERSION.SDK_INT >= 26, WindowCompat.getInsetsController(window, window.getDecorView())
                    .isAppearanceLightNavigationBars());
            SystemBars.enableOnOlderAndroid(window, Color.BLACK);
            assertFalse(WindowCompat.getInsetsController(window, window.getDecorView())
                    .isAppearanceLightNavigationBars());
        }
    }

    @Test
    public void theNewMessageScreenKeepsClearOfTheBars() {
        ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class).setup();
        ComposeActivity activity = controller.get();

        layOutUnder(activity, barAlongTheBottom());

        assertEquals(STATUS_BAR, topOf(activity.findViewById(R.id.toolbar)));
        assertEquals(NAVIGATION_BAR, activity.findViewById(R.id.compose_fields).getPaddingBottom());
        controller.pause().stop().destroy();
    }

    @Test
    @Config(qualifiers = "w360dp-h340dp")
    public void theCoverComposeAndContactListKeepClearOfTheKeyboard() {
        ActivityController<ComposeActivity> compose = Robolectric.buildActivity(ComposeActivity.class).setup();
        ActivityController<ContactSearchActivity> contacts =
                Robolectric.buildActivity(ContactSearchActivity.class).setup();
        int keyboard = 160;
        WindowInsetsCompat typing = new WindowInsetsCompat.Builder(barAlongTheBottom())
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
                .setVisible(WindowInsetsCompat.Type.ime(), true)
                .build();

        layOutUnder(compose.get(), typing);
        layOutUnder(contacts.get(), typing);
        assertEquals(keyboard, compose.get().findViewById(R.id.compose_fields).getPaddingBottom());
        assertEquals(keyboard, contacts.get().findViewById(R.id.list).getPaddingBottom());
        layOutUnder(compose.get(), barAlongTheBottom());
        layOutUnder(contacts.get(), barAlongTheBottom());
        assertEquals(NAVIGATION_BAR, compose.get().findViewById(R.id.compose_fields).getPaddingBottom());
        assertEquals(NAVIGATION_BAR, contacts.get().findViewById(R.id.list).getPaddingBottom());
        contacts.pause().stop().destroy();
        compose.pause().stop().destroy();
    }

    @Test
    public void theContactSearchFieldSitsBelowTheStatusBar() {
        ActivityController<ContactSearchActivity> controller =
                Robolectric.buildActivity(ContactSearchActivity.class).setup();
        ContactSearchActivity activity = controller.get();

        layOutUnder(activity, barAlongTheBottom());

        assertEquals(STATUS_BAR, activity.findViewById(R.id.status_bar_space).getHeight());
        assertEquals(STATUS_BAR, topOf(activity.findViewById(R.id.field)));
        assertEquals(NAVIGATION_BAR, activity.findViewById(R.id.list).getPaddingBottom());
        controller.pause().stop().destroy();
    }

    @Test
    public void theShareScreenKeepsItsSendButtonAboveTheNavigationBar() {
        ActivityController<ShareMediaActivity> controller = Robolectric.buildActivity(ShareMediaActivity.class, share())
                .setup();
        ShareMediaActivity activity = controller.get();

        layOutUnder(activity, barAlongTheBottom());

        assertEquals(STATUS_BAR, topOf(activity.findViewById(R.id.toolbar)));
        View sendBar = activity.findViewById(R.id.send_bar);
        assertEquals(NAVIGATION_BAR, sendBar.getPaddingBottom());
        assertEquals(activity.getWindow().getDecorView().getHeight(), topOf(sendBar) + sendBar.getHeight());
        controller.pause().stop().destroy();
    }

    @Test
    public void theShareScreenKeepsClearOfANavigationBarAlongTheSide() {
        // A phone in landscape with three-button navigation puts the bar along a side.
        ActivityController<ShareMediaActivity> controller = Robolectric.buildActivity(ShareMediaActivity.class, share())
                .setup();
        ShareMediaActivity activity = controller.get();

        layOutUnder(activity, new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, NAVIGATION_BAR, 0))
                .build());

        for (int id : new int[] {R.id.toolbar, R.id.share_header, R.id.list, R.id.send_bar}) {
            assertEquals(NAVIGATION_BAR, activity.findViewById(id).getPaddingRight());
        }
        assertEquals(0, activity.findViewById(R.id.send_bar).getPaddingBottom());
        controller.pause().stop().destroy();
    }

    @Test
    public void aListsRowsReachUnderACutoutAndPadTheirContentClearOfIt() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        RecyclerView list = rows(controller.get());
        int[] sidesChanged = new int[1];
        SystemBars.padRows(list, () -> sidesChanged[0]++);

        layOutUnder(controller.get(), cutoutAlong(Gravity.LEFT));

        assertEquals(0, list.getPaddingLeft());
        assertEquals(0, list.getPaddingRight());
        assertTrue(list.getChildCount() > 0);
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            assertEquals(0, row.getLeft());
            assertEquals(list.getWidth(), row.getRight());
            assertEquals(ROW_PADDING + CUTOUT, row.getPaddingLeft());
            assertEquals(ROW_PADDING, row.getPaddingRight());
        }
        assertEquals(1, sidesChanged[0]);
        controller.pause().stop().destroy();
    }

    @Test
    public void turningToTheOtherLandscapeMovesTheRowsPaddingToTheCutoutsNewSide() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        RecyclerView list = rows(controller.get());
        int[] sidesChanged = new int[1];
        SystemBars.padRows(list, () -> sidesChanged[0]++);
        layOutUnder(controller.get(), cutoutAlong(Gravity.LEFT));

        layOutUnder(controller.get(), cutoutAlong(Gravity.RIGHT));
        assertRowsClearOfACutoutOnTheRight(list);
        assertEquals(2, sidesChanged[0]);

        // Rows the list brings in or reuses later get the same, and nothing adds up.
        list.scrollToPosition(ROWS - 1);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertRowsClearOfACutoutOnTheRight(list);
        list.scrollToPosition(0);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertRowsClearOfACutoutOnTheRight(list);

        // The same sides again change nothing.
        layOutUnder(controller.get(), cutoutAlong(Gravity.RIGHT));
        assertEquals(2, sidesChanged[0]);
        controller.pause().stop().destroy();
    }

    private static void assertRowsClearOfACutoutOnTheRight(RecyclerView list) {
        assertTrue(list.getChildCount() > 0);
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            assertEquals(ROW_PADDING, row.getPaddingLeft());
            assertEquals(ROW_PADDING + CUTOUT, row.getPaddingRight());
        }
    }

    /** A list filling the activity, with rows whose own layout pads them {@link #ROW_PADDING} on both sides. */
    private static RecyclerView rows(Activity activity) {
        RecyclerView list = new RecyclerView(activity);
        list.setLayoutManager(new LinearLayoutManager(activity));
        list.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @NonNull
            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                TextView row = new TextView(parent.getContext());
                row.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200));
                row.setPadding(ROW_PADDING, 0, ROW_PADDING, 0);
                return new RecyclerView.ViewHolder(row) {};
            }

            @Override
            public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
                ((TextView) holder.itemView).setText("Row " + position);
            }

            @Override
            public int getItemCount() {
                return ROWS;
            }
        });
        activity.setContentView(list);
        // The window hands the new content its own insets on the next pass; the tests' come after.
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        return list;
    }

    /** A phone in landscape with gesture navigation: the status bar on top, the cutout along one side. */
    private static WindowInsetsCompat cutoutAlong(int side) {
        return new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.displayCutout(),
                        side == Gravity.LEFT ? Insets.of(CUTOUT, 0, 0, 0) : Insets.of(0, 0, CUTOUT, 0))
                .build();
    }

    /** A phone in portrait: the status bar on top, the navigation bar along the bottom. */
    private static WindowInsetsCompat barAlongTheBottom() {
        return new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, NAVIGATION_BAR))
                .build();
    }

    /** Text shared from another app. */
    private Intent share() {
        return new Intent(context, ShareMediaActivity.class)
                .setAction(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "Hello");
    }

    /** Where the view's top edge is in the window. */
    private static int topOf(View view) {
        int[] location = new int[2];
        view.getLocationInWindow(location);
        return location[1];
    }

    /** Hands the insets to the activity's views, as a window drawn under the system bars gets them, and lays them out. */
    private static void layOutUnder(Activity activity, WindowInsetsCompat insets) {
        ViewCompat.dispatchApplyWindowInsets(activity.findViewById(android.R.id.content), insets);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
    }
}
