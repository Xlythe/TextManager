package com.xlythe.sms;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.view.View;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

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

/** From Android 15 the window reaches under the system bars; the new message, contact search and share screens keep clear of them. */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 30)
public class SystemBarsTest {
    // The status bar's height, in pixels.
    private static final int STATUS_BAR = 63;
    // The navigation bar's height, or its width along a side, in pixels.
    private static final int NAVIGATION_BAR = 126;

    // The application the screens run in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        TelephonyTestSetup.install(context);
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
