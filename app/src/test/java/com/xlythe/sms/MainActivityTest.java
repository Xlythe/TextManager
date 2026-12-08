package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;

import android.Manifest;
import android.app.Application;
import android.app.role.RoleManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.snackbar.Snackbar;
import com.xlythe.textmanager.text.TestThreads;
import com.xlythe.textmanager.text.Text;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowRoleManager;

import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class MainActivityTest {
    // The status bar's height, in pixels, for the tests that lay the list out under the system bars.
    private static final int STATUS_BAR = 63;
    // The navigation bar's height, or its width along a side, in pixels.
    private static final int NAVIGATION_BAR = 126;

    // The application the activity runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    // Makes Fetch the default SMS app, and lets a test take that away and give it back.
    private ShadowRoleManager roles;

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS,
                Manifest.permission.RECEIVE_MMS, Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_PHONE_NUMBERS, Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.POST_NOTIFICATIONS);
        ShadowPackageManager packages = Shadow.extract(context.getPackageManager());
        packages.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        roles = Shadow.extract(context.getSystemService(RoleManager.class));
        roles.addAvailableRole(RoleManager.ROLE_SMS);
        roles.addHeldRole(RoleManager.ROLE_SMS);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            NoConversations provider = new NoConversations();
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
    }

    @Test
    public void returningToTheListKeepsItsAdapterAndDecorations() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        RecyclerView list = controller.get().findViewById(R.id.list);
        RecyclerView.Adapter<?> adapter = list.getAdapter();
        int decorations = list.getItemDecorationCount();

        // Opening a conversation and coming back.
        controller.pause().stop().restart().start().resume();

        assertSame(adapter, list.getAdapter());
        assertEquals(decorations, list.getItemDecorationCount());
        controller.pause().stop().destroy();
    }

    @Test
    public void becomingTheDefaultAppOutsideTheListHidesItsPrompt() {
        roles.removeHeldRole(RoleManager.ROLE_SMS);
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        View prompt = controller.get().findViewById(R.id.layout_default_sms);
        assertEquals(View.VISIBLE, prompt.getVisibility());

        // The user picks this app as the default from the system settings.
        roles.addHeldRole(RoleManager.ROLE_SMS);
        controller.pause().resume();

        assertEquals(View.GONE, prompt.getVisibility());
        assertEquals(View.VISIBLE, controller.get().findViewById(R.id.empty_state).getVisibility());
        controller.pause().stop().destroy();
    }

    @Test
    public void selectingAConversationGivesTheStatusBarDarkIconsWhereTheActionBarReachesUnderIt() {
        // From Android 15 the white selection bar reaches under the transparent status bar.
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        WindowInsetsControllerCompat bars =
                WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView());
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        com.xlythe.textmanager.text.Thread thread = TestThreads.of(42, latest);

        activity.onItemLongClicked(thread);
        assertEquals(Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM, bars.isAppearanceLightStatusBars());

        // Deselecting the only conversation closes the selection bar.
        activity.onItemLongClicked(thread);
        assertFalse(bars.isAppearanceLightStatusBars());
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void theAppBarStartsBelowTheStatusBarAndTheListEndsAboveTheNavigationBar() {
        // From Android 15 the window reaches under the system bars, which is what's handed down here.
        skipBubblePrompt();
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        int fabMargin = activity.getResources().getDimensionPixelSize(R.dimen.fab_margin);

        layOutUnder(activity, new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, NAVIGATION_BAR))
                .build());

        int[] toolbar = new int[2];
        activity.findViewById(R.id.toolbar).getLocationInWindow(toolbar);
        assertEquals(STATUS_BAR, toolbar[1]);
        assertEquals(NAVIGATION_BAR, activity.findViewById(R.id.list).getPaddingBottom());
        int windowHeight = activity.getWindow().getDecorView().getHeight();
        assertEquals(windowHeight - NAVIGATION_BAR - fabMargin, bottomOf(activity.findViewById(R.id.fab)));
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void aNavigationBarAlongTheSideIsKeptClearOf() {
        // A phone in landscape with three-button navigation puts the bar along a side.
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        int fabMargin = activity.getResources().getDimensionPixelSize(R.dimen.fab_margin);

        layOutUnder(activity, new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, NAVIGATION_BAR, 0))
                .build());

        assertEquals(NAVIGATION_BAR, activity.findViewById(R.id.toolbar).getPaddingRight());
        assertEquals(NAVIGATION_BAR, activity.findViewById(R.id.list).getPaddingRight());
        assertEquals(0, activity.findViewById(R.id.list).getPaddingBottom());
        assertEquals(fabMargin + NAVIGATION_BAR, margins(activity.findViewById(R.id.fab)).rightMargin);
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void theButtonSitsOnTheBubblePromptNotABarsHeightAboveIt() {
        // Until bubbles are allowed the list asks for them in a snackbar, which keeps clear of the
        // navigation bar itself.
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        int fabMargin = activity.getResources().getDimensionPixelSize(R.dimen.fab_margin);

        layOutUnder(activity, new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, NAVIGATION_BAR))
                .build());

        View snackbar = null;
        CoordinatorLayout root = (CoordinatorLayout) activity.findViewById(R.id.fab).getParent();
        for (int i = 0; i < root.getChildCount(); i++) {
            if (root.getChildAt(i) instanceof Snackbar.SnackbarLayout) snackbar = root.getChildAt(i);
        }
        int[] prompt = new int[2];
        snackbar.getLocationInWindow(prompt);
        assertEquals(prompt[1] - fabMargin, bottomOf(activity.findViewById(R.id.fab)));
        controller.pause().stop().destroy();
    }

    /** Records that the list already asked for bubbles, as after a tap on the prompt, so it doesn't ask again. */
    private void skipBubblePrompt() {
        context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).edit()
                .putBoolean("request_bubble_permissions", true).commit();
    }

    /** Where the view's bottom edge is in the window. */
    private static int bottomOf(View view) {
        int[] location = new int[2];
        view.getLocationInWindow(location);
        return location[1] + view.getHeight();
    }

    /** Hands the insets to the activity's views, as a window drawn under the system bars gets them, and lays them out. */
    private static void layOutUnder(MainActivity activity, WindowInsetsCompat insets) {
        ViewCompat.dispatchApplyWindowInsets(activity.findViewById(android.R.id.content), insets);
        // Long enough for a snackbar to finish sliding in.
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
    }

    private static ViewGroup.MarginLayoutParams margins(View view) {
        return (ViewGroup.MarginLayoutParams) view.getLayoutParams();
    }

    /** A telephony provider without any conversations. */
    public static final class NoConversations extends ContentProvider {
        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            return new MatrixCursor(projection == null ? new String[] {"_id"} : projection);
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            return 0;
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            return 0;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }
    }
}
