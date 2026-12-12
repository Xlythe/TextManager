package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.role.RoleManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.content.Context;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.net.Uri;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Xml;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.view.ActionMode;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.xlythe.messaging.theme.MessagingTheme;
import com.xlythe.sms.adapter.ThreadAdapter;
import com.xlythe.sms.util.ColorUtils;
import com.xlythe.textmanager.text.TestThreads;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.Thread;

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
import org.robolectric.util.ReflectionHelpers;
import org.xmlpull.v1.XmlPullParser;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class MainActivityTest {
    // The status bar's height, in pixels, for the tests that lay the list out under the system bars.
    private static final int STATUS_BAR = 63;
    // The navigation bar's height, or its width along a side, in pixels.
    private static final int NAVIGATION_BAR = 126;
    // The bar's height under gesture navigation, which shows only a handle there.
    private static final int GESTURE_HANDLE = 48;
    // How far a display cutout reaches in from a side, as on a phone in landscape, in pixels.
    private static final int CUTOUT = 128;

    // The application the activity runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    // Makes Fetch the default SMS app, and lets a test take that away and give it back.
    private ShadowRoleManager roles;

    @Before
    public void setUp() throws ClassNotFoundException {
        // Tests on one Android version share Material's snackbar queue, and an activity destroyed
        // with its snackbar up leaves it there, so the next test's snackbar would wait behind it.
        Object snackbars = ReflectionHelpers.callStaticMethod(
                Class.forName("com.google.android.material.snackbar.SnackbarManager"), "getInstance");
        ReflectionHelpers.setField(snackbars, "currentSnackbar", null);
        ReflectionHelpers.setField(snackbars, "nextSnackbar", null);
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
    public void theInboxSearchBarOpensSearchAndTheAvatarOpensSettings() {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            assertEquals(View.VISIBLE, activity.findViewById(R.id.inbox_search_bar).getVisibility());
            activity.findViewById(R.id.inbox_search).performClick();
            assertEquals(MessageSearchActivity.class.getName(),
                    shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
            activity.findViewById(R.id.inbox_avatar).performClick();
            assertEquals(SettingsActivity.class.getName(),
                    shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h340dp")
    public void coverInboxOffersNewMessageInThePinnedToolbar() {
        roles.removeHeldRole(RoleManager.ROLE_SMS);
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        Toolbar toolbar = activity.findViewById(R.id.toolbar);
        ShadowLooper.idleMainLooper();
        assertFalse(toolbar.getMenu().findItem(R.id.action_compose).isVisible());

        roles.addHeldRole(RoleManager.ROLE_SMS);
        controller.pause().resume();
        ShadowLooper.idleMainLooper();
        assertEquals(0, ((AppBarLayout.LayoutParams) toolbar.getLayoutParams()).getScrollFlags());
        assertEquals(View.GONE, activity.findViewById(R.id.fab).getVisibility());
        assertTrue(toolbar.getMenu().findItem(R.id.action_compose).isVisible());
        assertTrue(toolbar.getMenu().performIdentifierAction(R.id.action_compose, 0));
        assertEquals(ComposeActivity.class.getName(), shadowOf(activity).getNextStartedActivity()
                .getComponent().getClassName());
        controller.pause().stop().destroy();
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    public void untilFetchIsTheDefaultTheInboxAsksInTheMiddleOfTheSheet() {
        roles.removeHeldRole(RoleManager.ROLE_SMS);
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        View prompt = activity.findViewById(R.id.layout_default_sms);
        View sheet = activity.findViewById(R.id.sheet);
        View title = prompt.findViewById(R.id.default_sms_title);

        assertEquals(View.VISIBLE, prompt.getVisibility());
        assertEquals(activity.getString(R.string.default_sms_title),
                ((TextView) title).getText().toString());
        // Centred in the sheet, rather than at its top with the rest of it empty.
        ViewGroup content = (ViewGroup) title.getParent();
        View first = content.getChildAt(0);
        View last = content.getChildAt(content.getChildCount() - 1);
        int above = topInWindow(first) - topInWindow(sheet);
        int below = topInWindow(sheet) + sheet.getHeight() - topInWindow(last) - last.getHeight();
        assertTrue("the prompt is at the sheet's top", above > sheet.getHeight() / 5);
        assertTrue("the prompt isn't centred: " + above + " above, " + below + " below",
                Math.abs(above - below) <= sheet.getHeight() / 10);
        // Nothing can be sent yet, so there's no button to start a conversation.
        assertEquals(View.GONE, activity.findViewById(R.id.fab).getVisibility());
        MaterialButton set = prompt.findViewById(R.id.request_default_sms);
        assertEquals(activity.getString(R.string.default_sms_set), set.getText().toString());
        // Filled with the brand teal.
        assertEquals(ContextCompat.getColor(activity, R.color.scheme_primary),
                set.getBackgroundTintList().getColorForState(set.getDrawableState(), Color.TRANSPARENT));
        // It's the inbox, under its own app bar, rather than a screen of its own.
        assertEquals(View.VISIBLE, activity.findViewById(R.id.toolbar).getVisibility());

        set.performClick();
        assertNotNull("Set as default asked nothing", shadowOf(activity).getNextStartedActivityForResult());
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
        assertTrue(controller.get().findViewById(R.id.fab).isEnabled());
        controller.pause().stop().destroy();
    }

    @Test
    public void selectingAConversationGivesTheStatusBarDarkIconsWhereTheActionBarReachesUnderIt() {
        // The light selection bar reaches under the transparent status bar.
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        WindowInsetsControllerCompat bars =
                WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView());
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Thread thread = TestThreads.of(42, latest);

        activity.onItemLongClicked(thread);
        assertTrue(bars.isAppearanceLightStatusBars());

        // Deselecting the only conversation closes the selection bar.
        activity.onItemLongClicked(thread);
        assertFalse(bars.isAppearanceLightStatusBars());
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void theAppBarStartsBelowTheStatusBarAndTheListEndsAboveTheNavigationBar() {
        // The window hands the status and navigation insets to the layout.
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
        assertEquals(NAVIGATION_BAR + composeButtonClearance(activity),
                activity.findViewById(R.id.list).getPaddingBottom());
        int windowHeight = activity.getWindow().getDecorView().getHeight();
        assertEquals(windowHeight - NAVIGATION_BAR - fabMargin, bottomOf(activity.findViewById(R.id.fab)));
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void aNavigationBarAlongTheSideIsKeptClearOf() {
        // A phone in landscape with three-button navigation puts the bar along a side.
        skipBubblePrompt();
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        int fabMargin = activity.getResources().getDimensionPixelSize(R.dimen.fab_margin);

        layOutUnder(activity, new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, NAVIGATION_BAR, 0))
                .build());

        assertEquals(NAVIGATION_BAR, activity.findViewById(R.id.toolbar).getPaddingRight());
        // The rows reach under the bar and pad their own content.
        assertEquals(0, activity.findViewById(R.id.list).getPaddingRight());
        assertEquals(composeButtonClearance(activity), activity.findViewById(R.id.list).getPaddingBottom());
        assertEquals(fabMargin + NAVIGATION_BAR, margins(activity.findViewById(R.id.fab)).rightMargin);
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void theListReachesUnderACutoutAndItsHeadersKeepClearOfIt() {
        skipBubblePrompt();
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        RecyclerView list = activity.findViewById(R.id.list);

        layOutUnder(activity, new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(CUTOUT, 0, 0, 0))
                .build());

        // No band of background beside the rows: the list reaches the cutout's side.
        assertEquals(0, list.getPaddingLeft());
        // A section header, made as the list makes them, keeps its text clear of the cutout.
        View header = ((ThreadAdapter) list.getAdapter()).onCreateHeaderViewHolder(list).itemView;
        assertEquals(CUTOUT, header.getPaddingLeft());
        assertEquals(0, header.getPaddingRight());
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void rowsScrollingUnderTheGestureHandleAreVeiled() {
        // Under a bare handle, a row's text would read as struck through.
        skipBubblePrompt();
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();

        layOutUnder(activity, new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, GESTURE_HANDLE))
                .build());

        View space = activity.findViewById(R.id.navigation_bar_space);
        assertEquals(GESTURE_HANDLE, space.getLayoutParams().height);
        assertEquals(ContextCompat.getColor(activity, R.color.navigation_bar_scrim), colorOf(space));
        assertEquals(GESTURE_HANDLE + composeButtonClearance(activity),
                activity.findViewById(R.id.list).getPaddingBottom());
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void threeButtonsKeepTheScrimTheSystemDraws() {
        skipBubblePrompt();
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();

        layOutUnder(activity, new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, NAVIGATION_BAR))
                .setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, 0, 0, NAVIGATION_BAR))
                .build());

        View space = activity.findViewById(R.id.navigation_bar_space);
        assertEquals(NAVIGATION_BAR, space.getLayoutParams().height);
        assertEquals(Color.TRANSPARENT, colorOf(space));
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

    @Test
    @Config(minSdk = 30)
    public void theBubblePromptCanBeSwipedAwayInEitherDirection() {
        for (float direction : new float[] {-1, 1}) {
            context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).edit().clear().commit();
            ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
            MainActivity activity = controller.get();
            layOutUnder(activity, barAlongTheBottom());
            View prompt = bubblePrompt(activity);

            swipe(prompt, direction * prompt.getWidth());

            assertNull("Swiping " + (direction < 0 ? "left" : "right"), bubblePrompt(activity));
            int effect = Build.VERSION.SDK_INT >= 34 ? HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
                    : HapticFeedbackConstants.CONTEXT_CLICK;
            assertEquals(effect, shadowOf(prompt).lastHapticFeedbackPerformed());
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(minSdk = 30)
    public void aBubblePromptSwipedAwayDoesNotComeBack() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        layOutUnder(activity, barAlongTheBottom());
        View prompt = bubblePrompt(activity);

        swipe(prompt, prompt.getWidth());
        // Opening a conversation and coming back, then opening the app again.
        controller.pause().stop().restart().start().resume();
        layOutUnder(activity, barAlongTheBottom());
        assertNull(bubblePrompt(activity));
        controller.pause().stop().destroy();

        ActivityController<MainActivity> again = Robolectric.buildActivity(MainActivity.class).setup();
        layOutUnder(again.get(), barAlongTheBottom());
        assertNull(bubblePrompt(again.get()));
        again.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void returningToTheListKeepsTheBubblePromptItShows() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        layOutUnder(activity, barAlongTheBottom());
        View prompt = bubblePrompt(activity);

        // Opening a conversation and coming back.
        controller.pause().stop().restart().start().resume();
        layOutUnder(activity, barAlongTheBottom());

        assertSame(prompt, bubblePrompt(activity));
        controller.pause().stop().destroy();
    }

    @Test
    public void theTealRunsOnUnderTheAppBarAndTheRowsSitOnARoundedSheet() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        int teal = ContextCompat.getColor(activity, R.color.app_bar);
        View band = activity.findViewById(R.id.band);
        // The band belongs to the app bar, so it stays when the toolbar scrolls away.
        assertSame(activity.findViewById(R.id.appbar), band.getParent());
        ChipGroup filters = activity.findViewById(R.id.inbox_filters);
        assertSame(band, filters.getParent());
        assertEquals(View.VISIBLE, filters.getVisibility());
        assertEquals(R.id.inbox_all, filters.getCheckedChipId());
        assertEquals(teal, colorOf(band));
        // The sheet's corners show what's behind them: the same teal.
        assertEquals(teal, colorOf(activity.findViewById(R.id.coordinator)));

        View sheet = activity.findViewById(R.id.sheet);
        assertTrue(sheet.getClipToOutline());
        GradientDrawable shape = (GradientDrawable) sheet.getBackground();
        assertEquals(ContextCompat.getColor(activity, R.color.inbox_row), shape.getColor().getDefaultColor());
        float corner = activity.getResources().getDimension(R.dimen.inbox_sheet_corner);
        // Top left, top right, bottom right and bottom left, each as an x and y radius.
        float[] radii = shape.getCornerRadii();
        for (int i = 0; i < 4; i++) {
            assertEquals(corner, radii[i], 0f);
            assertEquals(0f, radii[i + 4], 0f);
        }
        assertSame(sheet, activity.findViewById(R.id.list).getParent());

        // The day headers are written on the sheet in the teal's text colour, with no band of their own.
        View header = activity.getLayoutInflater().inflate(R.layout.section, null);
        assertNull(header.getBackground());
        assertEquals(ContextCompat.getColor(activity, R.color.inbox_header_text),
                ((TextView) header.findViewById(R.id.section_text)).getCurrentTextColor());
        controller.pause().stop().destroy();
    }

    @Test
    public void deletingAConversationForgetsItsThemeAndColour() {
        MessagingTheme.chooseConversation(context, 42, "capoo");
        ColorUtils.setPreset(context, 42, 5);
        MessagingTheme.chooseConversation(context, 43, "capoo");
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        com.xlythe.textmanager.text.Thread thread = TestThreads.of(42, latest);

        activity.onItemLongClicked(thread);
        ActionMode mode = ReflectionHelpers.getField(activity, "mActionMode");
        ActionMode.Callback selection = ReflectionHelpers.getField(activity, "mActionModeCallback");
        assertTrue(selection.onActionItemClicked(mode, mode.getMenu().findItem(R.id.menu_remove)));

        assertNull(MessagingTheme.conversationChoice(context, 42));
        assertFalse(context.getSharedPreferences("conversation_colors", Context.MODE_PRIVATE).contains("42"));
        // Only the deleted conversation's.
        assertEquals("capoo", MessagingTheme.conversationChoice(context, 43));
        controller.pause().stop().destroy();
    }

    @Test
    public void selectingAConversationGivesTheBandTheSelectionBarsColour() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        View band = activity.findViewById(R.id.band);
        View coordinator = activity.findViewById(R.id.coordinator);
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Thread thread = TestThreads.of(42, latest);

        activity.onItemLongClicked(thread);
        int selectionBar = ContextCompat.getColor(activity, R.color.scheme_surface_container);
        assertEquals(selectionBar, colorOf(band));
        assertEquals(selectionBar, colorOf(coordinator));

        // Deselecting the only conversation closes the selection bar and brings the teal back.
        activity.onItemLongClicked(thread);
        int teal = ContextCompat.getColor(activity, R.color.app_bar);
        assertEquals(teal, colorOf(band));
        assertEquals(teal, colorOf(coordinator));
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30, shadows = ShadowCachingShortcutManager.class)
    public void removingAConversationLeavesNoShortcutTheSystemCached() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Thread thread = TestThreads.of(42, latest);
        // Long-lived, as ShortcutUtils makes a conversation's shortcut.
        ShortcutManagerCompat.pushDynamicShortcut(activity, new ShortcutInfoCompat.Builder(activity, thread.getId())
                .setShortLabel("+16505550123")
                .setIntent(new Intent(Intent.ACTION_VIEW))
                .setLongLived(true)
                .build());
        assertTrue("the conversation has no shortcut to remove", hasShortcut(thread.getId()));

        activity.onItemLongClicked(thread);
        ShadowLooper.idleMainLooper();
        removeButton(activity).performClick();

        assertFalse("the system still holds the removed conversation's shortcut", hasShortcut(thread.getId()));
        controller.pause().stop().destroy();
    }

    @Test
    public void theToolbarOnlyCollapsesWhenConversationsOverflowTheInbox() {
        skipBubblePrompt();
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        Toolbar toolbar = activity.findViewById(R.id.toolbar);
        AppBarLayout appBar = activity.findViewById(R.id.appbar);
        RecyclerView list = activity.findViewById(R.id.list);
        ExtendedFloatingActionButton startChat = activity.findViewById(R.id.fab);
        assertEquals(0, appBar.getTotalScrollRange());
        int expandedTop = topInWindow(toolbar);
        assertTrue(startChat.isExtended());

        while (list.getItemDecorationCount() > 0) {
            list.removeItemDecorationAt(0);
        }
        activity.findViewById(R.id.empty_state).setVisibility(View.GONE);
        list.setVisibility(View.VISIBLE);
        list.setAdapter(new PlainRows(1));
        ShadowLooper.idleMainLooper();
        drag(list, -list.getHeight() / 2);
        assertEquals(0, appBar.getTotalScrollRange());
        assertEquals(expandedTop, topInWindow(toolbar));

        list.setAdapter(new PlainRows(60));
        ShadowLooper.idleMainLooper();
        assertTrue(appBar.getTotalScrollRange() > 0);
        drag(list, -list.getHeight() / 2);
        assertTrue(topInWindow(toolbar) < expandedTop);
        assertFalse(startChat.isExtended());

        list.setAdapter(new PlainRows(1));
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertEquals(0, appBar.getTotalScrollRange());
        assertEquals(expandedTop, topInWindow(toolbar));
        controller.pause().stop().destroy();
    }

    @Test
    public void theAppBarCastsAShadowWhileTheListIsScrolledAndLiesFlatAtTheTop() throws Exception {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        AppBarLayout appBar = activity.findViewById(R.id.appbar);
        RecyclerView list = activity.findViewById(R.id.list);
        // The provider here has no conversations, so plain rows stand in for them, shown as the list
        // shows once it has some. The bar follows the list's scrolling, whatever its rows are.
        while (list.getItemDecorationCount() > 0) {
            list.removeItemDecorationAt(0);
        }
        list.setAdapter(new PlainRows(60));
        activity.findViewById(R.id.empty_state).setVisibility(View.GONE);
        list.setVisibility(View.VISIBLE);
        ShadowLooper.idleMainLooper();
        assertFalse(appBar.isLifted());
        assertEquals(0f, appBar.getElevation(), 0f);
        // Material 3 makes the shadow transparent; this bar keeps it.
        assertEquals(Color.BLACK, appBarAttribute(activity, android.R.attr.outlineAmbientShadowColor));
        assertEquals(Color.BLACK, appBarAttribute(activity, android.R.attr.outlineSpotShadowColor));

        // Rows scroll up under the bar.
        drag(list, -list.getHeight() / 2);
        assertTrue(list.canScrollVertically(-1));
        assertTrue(appBar.isLifted());
        assertTrue(appBar.getElevation() > 0f);

        // A conversation changing lays the screen out again, which must not drop the shadow.
        list.getAdapter().notifyItemChanged(0);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertTrue(list.canScrollVertically(-1));
        assertTrue(appBar.isLifted());
        assertTrue(appBar.getElevation() > 0f);

        // Back at the top, the bar lies flat again, and stays flat through the same change.
        drag(list, list.getHeight() * 3);
        assertFalse(list.canScrollVertically(-1));
        assertFalse(appBar.isLifted());
        list.getAdapter().notifyItemChanged(0);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertFalse(appBar.isLifted());
        assertEquals(0f, appBar.getElevation(), 0f);
        controller.pause().stop().destroy();
    }

    @Test
    public void theLastConversationScrollsAboveTheComposeButtonInBothDirections() {
        skipBubblePrompt();
        for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
            MainActivity activity = controller.get();
            activity.findViewById(android.R.id.content).setLayoutDirection(direction);
            RecyclerView list = activity.findViewById(R.id.list);
            while (list.getItemDecorationCount() > 0) {
                list.removeItemDecorationAt(0);
            }
            list.setAdapter(new PlainRows(60));
            activity.findViewById(R.id.empty_state).setVisibility(View.GONE);
            list.setVisibility(View.VISIBLE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                layOutUnder(activity, barAlongTheBottom());
            } else {
                ShadowLooper.idleMainLooper();
            }
            drag(list, -list.getHeight() / 2);

            list.scrollToPosition(list.getAdapter().getItemCount() - 1);
            ShadowLooper.idleMainLooper();
            list.scrollBy(0, list.getHeight());
            View last = list.getLayoutManager().findViewByPosition(list.getAdapter().getItemCount() - 1);
            assertNotNull(last);
            assertTrue(bottomOf(last) <= topInWindow(activity.findViewById(R.id.fab)));
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(minSdk = 30)
    public void theLastConversationScrollsAboveTheBubblePrompt() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        RecyclerView list = activity.findViewById(R.id.list);

        layOutUnder(activity, barAlongTheBottom());
        View prompt = bubblePrompt(activity);
        View navigationBarSpace = activity.findViewById(R.id.navigation_bar_space);
        assertEquals(NAVIGATION_BAR, navigationBarSpace.getHeight());
        assertTrue(prompt.getHeight() > 0);
        int composeButton = composeButtonClearance(activity);
        assertEquals(NAVIGATION_BAR + navigationBarSpace.getTop() - prompt.getTop() + composeButton,
                list.getPaddingBottom());

        // A later pass of the insets keeps the room.
        layOutUnder(activity, barAlongTheBottom());
        assertEquals(NAVIGATION_BAR + navigationBarSpace.getTop() - prompt.getTop() + composeButton,
                list.getPaddingBottom());

        // The compose button still needs clearance after the prompt is dismissed.
        swipe(prompt, prompt.getWidth());
        assertNull(bubblePrompt(activity));
        assertEquals(NAVIGATION_BAR + composeButton, list.getPaddingBottom());
        controller.pause().stop().destroy();
    }

    private static int composeButtonClearance(MainActivity activity) {
        View button = activity.findViewById(R.id.fab);
        return button.getHeight() + margins(button).bottomMargin;
    }

    /** Records that the list already asked for bubbles, as after a tap on the prompt, so it doesn't ask again. */
    private void skipBubblePrompt() {
        context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).edit()
                .putBoolean("request_bubble_permissions", true).commit();
    }

    /** A status bar along the top and a navigation bar along the bottom, as on a phone held upright. */
    private static WindowInsetsCompat barAlongTheBottom() {
        return new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, NAVIGATION_BAR))
                .build();
    }

    /** The snackbar asking for bubbles, or null if none shows. */
    @Nullable
    private static View bubblePrompt(MainActivity activity) {
        CoordinatorLayout root = (CoordinatorLayout) activity.findViewById(R.id.fab).getParent();
        for (int i = 0; i < root.getChildCount(); i++) {
            if (root.getChildAt(i) instanceof Snackbar.SnackbarLayout) return root.getChildAt(i);
        }
        return null;
    }

    /**
     * The colour the app bar in the inbox's layout resolves the attribute to, as the bar itself does
     * when inflated: its own attributes over its theme and style. Views here don't keep shadow
     * colours, so the layout is read instead.
     */
    private static int appBarAttribute(Context context, int attr) throws Exception {
        XmlResourceParser parser = context.getResources().getLayout(R.layout.activity_main);
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT) {
            if (type == XmlPullParser.START_TAG && parser.getName().equals(AppBarLayout.class.getName())) {
                break;
            }
        }
        AttributeSet attrs = Xml.asAttributeSet(parser);
        Context themed = new ContextThemeWrapper(context, R.style.AppTheme_AppBarOverlay);
        TypedArray values = themed.obtainStyledAttributes(attrs, new int[] {attr},
                com.google.android.material.R.attr.appBarLayoutStyle, 0);
        try {
            return values.getColor(0, Color.MAGENTA);
        } finally {
            values.recycle();
            parser.close();
        }
    }

    /**
     * Drags a finger down the view by {@code dy} (up when negative), then holds it still before
     * lifting it, so the list stops where the finger does rather than flinging on.
     */
    private static void drag(View view, int dy) {
        float x = view.getWidth() / 2f;
        float y = dy < 0 ? view.getHeight() * 0.9f : view.getHeight() * 0.1f;
        long start = SystemClock.uptimeMillis();
        long time = start;
        int steps = 20;
        view.dispatchTouchEvent(MotionEvent.obtain(start, time, MotionEvent.ACTION_DOWN, x, y, 0));
        for (int i = 1; i <= steps; i++) {
            time += 16;
            view.dispatchTouchEvent(MotionEvent.obtain(start, time, MotionEvent.ACTION_MOVE, x, y + (float) dy * i / steps, 0));
        }
        for (int i = 0; i < 10; i++) {
            time += 50;
            view.dispatchTouchEvent(MotionEvent.obtain(start, time, MotionEvent.ACTION_MOVE, x, y + dy, 0));
        }
        view.dispatchTouchEvent(MotionEvent.obtain(start, time, MotionEvent.ACTION_UP, x, y + dy, 0));
        // Long enough for the bar to finish snapping.
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
    }

    /** Drags a finger sideways across the view by the given distance, a positive one to the right, and lets go. */
    private static void swipe(View view, float distance) {
        ViewGroup parent = (ViewGroup) view.getParent();
        float x = view.getLeft() + view.getWidth() / 2f;
        float y = view.getTop() + view.getHeight() / 2f;
        long start = SystemClock.uptimeMillis();
        int steps = 10;
        parent.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y, 0));
        for (int i = 1; i <= steps; i++) {
            parent.dispatchTouchEvent(MotionEvent.obtain(start, start + i * 16L, MotionEvent.ACTION_MOVE,
                    x + distance * i / steps, y, 0));
        }
        parent.dispatchTouchEvent(MotionEvent.obtain(start, start + steps * 16L, MotionEvent.ACTION_UP,
                x + distance, y, 0));
        // Long enough for the snackbar to finish sliding away.
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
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

    /** The view's background colour, or transparent when it has none. */
    private static int colorOf(View view) {
        Drawable background = view.getBackground();
        return background instanceof ColorDrawable ? ((ColorDrawable) background).getColor() : Color.TRANSPARENT;
    }

    private static ViewGroup.MarginLayoutParams margins(View view) {
        return (ViewGroup.MarginLayoutParams) view.getLayoutParams();
    }

    /** Rows of plain text, as many as asked for, each a fixed height. */
    private static final class PlainRows extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        // How many rows the list holds.
        private final int count;

        PlainRows(int count) {
            this.count = count;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            TextView row = new TextView(parent.getContext());
            row.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 72));
            return new RecyclerView.ViewHolder(row) {};
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            ((TextView) holder.itemView).setText("Row " + position);
        }

        @Override
        public int getItemCount() {
            return count;
        }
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

    /** Whether the system holds a shortcut with this id, as a dynamic shortcut or a cached one. */
    private boolean hasShortcut(String id) {
        for (ShortcutInfoCompat shortcut : ShortcutManagerCompat.getShortcuts(context,
                ShortcutManagerCompat.FLAG_MATCH_DYNAMIC | ShortcutManagerCompat.FLAG_MATCH_CACHED)) {
            if (id.equals(shortcut.getId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The selection bar's remove button. It shows only its icon, so its title is its content
     * description.
     */
    private static View removeButton(MainActivity activity) {
        ArrayList<View> found = new ArrayList<>();
        activity.getWindow().getDecorView().findViewsWithText(found, activity.getString(R.string.action_remove),
                View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertEquals("the selection bar has no single remove button", 1, found.size());
        return found.get(0);
    }

    private static int topInWindow(View view) {
        int[] location = new int[2];
        view.getLocationInWindow(location);
        return location[1];
    }
}
