package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.role.RoleManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.BlockedNumberContract;
import android.provider.ContactsContract;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.AppBarLayout;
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
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowRoleManager;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowSubscriptionManager;
import org.robolectric.shadows.ShadowTelephonyManager;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** The conversation details screen offers blocking only while Fetch may block numbers. */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class InfoActivityTest {
    // The status bar's height, in pixels.
    private static final int STATUS_BAR = 63;

    // How far a display cutout along one side reaches in, in pixels.
    private static final int CUTOUT = 128;

    // The width of three-button navigation along a side in landscape, or its height below, in pixels.
    private static final int NAVIGATION_BAR = 126;

    // The application the screen runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    // Makes Fetch the default SMS app, and lets a test take that away.
    private ShadowRoleManager roles;

    // Stands in for the system's blocked numbers, which refuse any app but the default SMS app.
    private RefusingBlockedNumbers blockedNumbers;

    @Before
    public void setUp() {
        roles = TelephonyTestSetup.install(context);
        blockedNumbers = new RefusingBlockedNumbers();
        TelephonyTestSetup.register(context, BlockedNumberContract.AUTHORITY, blockedNumbers);
    }

    @Test
    public void dualSimAccessIsOptionalAndOnlyOfferedInGroupInfo() {
        shadowOf(context).denyPermissions(Manifest.permission.READ_PHONE_STATE);
        ShadowTelephonyManager modem = shadowOf(context.getSystemService(TelephonyManager.class));
        modem.setPhoneCount(2);
        modem.setActiveModemCount(2);
        try (ActivityController<InfoActivity> single = open("+12025550147")) {
            assertEquals(View.GONE, single.get().findViewById(R.id.info_exclude_sims).getVisibility());
        }
        try (ActivityController<InfoActivity> group = open("+12025550147", "+12025550148")) {
            InfoActivity info = group.get();
            View offer = info.findViewById(R.id.info_exclude_sims);
            assertEquals(View.VISIBLE, offer.getVisibility());
            assertNull(shadowOf(info).getLastRequestedPermission());
            offer.performClick();
            ShadowActivity.PermissionsRequest request = shadowOf(info).getLastRequestedPermission();
            assertEquals(Manifest.permission.READ_PHONE_STATE, request.requestedPermissions[0]);
            info.onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
                    new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
            assertEquals(2, ((ViewGroup) info.findViewById(R.id.holder)).getChildCount());
        }
    }

    private void installTwoLines() {
        shadowOf(context).denyPermissions(Manifest.permission.READ_PHONE_STATE);
        TelephonyManager phone = context.getSystemService(TelephonyManager.class);
        ShadowTelephonyManager modem = shadowOf(phone);
        modem.setPhoneCount(2);
        modem.setSimCountryIso("us");
        modem.setLine1Number("+12025550101");
        modem.setTelephonyManagerForSubscriptionId(1, phone);
        TelephonyManager other = Shadow.newInstanceOf(TelephonyManager.class);
        shadowOf(other).setLine1Number("+12025550102");
        modem.setTelephonyManagerForSubscriptionId(2, other);
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(1);
        shadowOf(context.getSystemService(SubscriptionManager.class)).setActiveSubscriptionInfos(
                ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder().setId(1).buildSubscriptionInfo(),
                ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder().setId(2).buildSubscriptionInfo());
    }

    @Test
    @Config(sdk = 29)
    public void groupInfoTracksPhoneAccessChangedInSettings() {
        installTwoLines();
        try (ActivityController<InfoActivity> group = open("+12025550102", "+12025550147", "+12025550148")) {
            InfoActivity info = group.get();
            ViewGroup rows = info.findViewById(R.id.holder);
            group.pause();
            shadowOf(context).grantPermissions(Manifest.permission.READ_PHONE_STATE);
            group.resume();
            assertEquals(2, rows.getChildCount());
            assertEquals(View.GONE, info.findViewById(R.id.info_exclude_sims).getVisibility());
            assertEquals(Activity.RESULT_OK, shadowOf(info).getResultCode());

            group.pause();
            shadowOf(context).denyPermissions(Manifest.permission.READ_PHONE_STATE);
            group.resume();
            assertEquals(3, rows.getChildCount());
            assertEquals(View.VISIBLE, info.findViewById(R.id.info_exclude_sims).getVisibility());
        }
    }

    @Test
    @Config(sdk = 29)
    public void grantingAccessOutsideInfoUpdatesTheOpenConversationAndSignalsTheInbox() {
        installTwoLines();
        Text latest = new Text.Builder().addRecipients(context, "+12025550102", "+12025550147", "+12025550148")
                .message("Hi").build();
        Intent intent = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(latest.getThreadIdAsLong(), latest));
        try (ActivityController<MessageActivity> chat = Robolectric.buildActivity(MessageActivity.class, intent).setup()) {
            MessageActivity activity = chat.get();
            assertTrue(titleDigits(activity).contains("5550102"));
            chat.pause();
            shadowOf(context).grantPermissions(Manifest.permission.READ_PHONE_STATE);
            chat.resume();
            assertFalse(titleDigits(activity).contains("5550102"));
            assertTrue(titleDigits(activity).contains("5550147"));
            assertTrue(titleDigits(activity).contains("5550148"));
            assertEquals(Activity.RESULT_OK, shadowOf(activity).getResultCode());
        }
    }

    private static String titleDigits(MessageActivity activity) {
        TextView name = activity.findViewById(R.id.conversation_name);
        return name.getText().toString().replaceAll("[^0-9]", "");
    }

    @Test
    @Config(sdk = 29)
    public void grantingPhoneAccessRefreshesTheGroupWithoutTheSecondSim() {
        installTwoLines();
        try (ActivityController<InfoActivity> group = open("+12025550102", "+12025550147", "+12025550148")) {
            InfoActivity info = group.get();
            ViewGroup rows = info.findViewById(R.id.holder);
            assertEquals(3, rows.getChildCount());
            info.findViewById(R.id.info_exclude_sims).performClick();
            ShadowActivity.PermissionsRequest request = shadowOf(info).getLastRequestedPermission();
            shadowOf(context).grantPermissions(Manifest.permission.READ_PHONE_STATE);
            info.onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
                    new int[]{android.content.pm.PackageManager.PERMISSION_GRANTED});
            assertEquals(2, rows.getChildCount());
            assertEquals(View.GONE, info.findViewById(R.id.info_exclude_sims).getVisibility());
            assertEquals(Activity.RESULT_OK, shadowOf(info).getResultCode());
        }
    }

    @Test
    public void anotherDefaultSmsAppHidesBlocking() {
        roles.removeHeldRole(RoleManager.ROLE_SMS);

        ActivityController<InfoActivity> controller = open("+12025550147");

        assertEquals(View.GONE, controller.get().findViewById(R.id.participant_block).getVisibility());
        assertEquals(0, blockedNumbers.refused);
        controller.pause().stop().destroy();
    }

    @Test
    public void losingTheDefaultRoleWhileOpenLeavesThePersonUnblocked() {
        ActivityController<InfoActivity> controller = open("+12025550147");
        Button block = controller.get().findViewById(R.id.participant_block);

        // Another app becomes the default SMS app, so the system refuses the change.
        roles.removeHeldRole(RoleManager.ROLE_SMS);
        block.performClick();

        assertTrue(blockedNumbers.refused > 0);
        assertFalse(block.isActivated());
        assertEquals(context.getString(R.string.info_block), block.getText().toString());
        controller.pause().stop().destroy();
    }

    @Test
    public void eachPersonInAGroupIsBlockedAlone() {
        BlockedNumbers blocked = new BlockedNumbers();
        TelephonyTestSetup.register(context, BlockedNumberContract.AUTHORITY, blocked);
        ActivityController<InfoActivity> controller = open("+12025550148", "+12025550149");
        View first = rowShowing(controller.get(), "202-555-0148");
        View second = rowShowing(controller.get(), "202-555-0149");

        first.findViewById(R.id.participant_block).performClick();

        assertEquals(Collections.singleton("+12025550148"), blocked.numbers);
        Button firstBlock = first.findViewById(R.id.participant_block);
        Button secondBlock = second.findViewById(R.id.participant_block);
        assertTrue(firstBlock.isActivated());
        assertEquals(context.getString(R.string.info_unblock), firstBlock.getText().toString());
        assertFalse(secondBlock.isActivated());

        firstBlock.performClick();

        assertTrue(blocked.numbers.isEmpty());
        assertEquals(context.getString(R.string.info_block), firstBlock.getText().toString());
        controller.pause().stop().destroy();
    }

    @Test
    public void aSavedNumberShowsItsNameAndKind() {
        TelephonyTestSetup.register(context, ContactsContract.AUTHORITY, new SavedContacts("+14155550134", "Maya Okafor"));
        ActivityController<InfoActivity> controller = open("+14155550134", "+12025550150");

        View maya = rowShowing(controller.get(), "Maya Okafor");
        TextView details = maya.findViewById(R.id.participant_details);
        assertTrue(details.getText().toString().contains("415-555-0134"));
        assertTrue(details.getText().toString().contains("Mobile"));
        assertEquals(View.VISIBLE, maya.findViewById(R.id.participant_avatar).getVisibility());

        // A number no contact has is its own name, with nothing under it.
        View stranger = rowShowing(controller.get(), "202-555-0150");
        assertEquals(View.GONE, stranger.findViewById(R.id.participant_details).getVisibility());
        controller.pause().stop().destroy();
    }

    @Test
    public void aSingleSavedContactIsNamedOnceAboveTheirNumber() {
        TelephonyTestSetup.register(context, ContactsContract.AUTHORITY, new SavedContacts("+14155550135", "Maya Okafor"));
        ActivityController<InfoActivity> controller = open("+14155550135");
        InfoActivity activity = controller.get();

        assertEquals("Maya Okafor", ((TextView) activity.findViewById(R.id.name)).getText().toString());
        View row = rowShowing(activity, "415-555-0135");
        assertEquals(View.GONE, row.findViewById(R.id.participant_avatar).getVisibility());
        assertEquals("Mobile", ((TextView) row.findViewById(R.id.participant_details)).getText().toString());
        controller.pause().stop().destroy();
    }

    @Test
    public void editUsesTheSavedContactAndThePageRefreshesWhenTheEditorReturns() {
        SavedContacts contacts = new SavedContacts("+14155550135", "Maya Okafor");
        TelephonyTestSetup.register(context, ContactsContract.AUTHORITY, contacts);
        try (ActivityController<InfoActivity> controller = open("+14155550135")) {
            InfoActivity details = controller.get();
            Button edit = details.findViewById(R.id.participant_edit);
            assertEquals(context.getString(R.string.info_edit_contact), edit.getText().toString());
            assertTrue(edit.performClick());
            ShadowActivity.IntentForResult editor = shadowOf(details).getNextStartedActivityForResult();
            assertNotNull(editor);
            assertEquals(ContactEditorActivity.class.getName(), editor.intent.getComponent().getClassName());
            assertEquals(ContactsContract.Contacts.getLookupUri(7L, "saved"), editor.intent.getData());

            contacts.name = "Maya Rivera";
            assertTrue(details.getActivityResultRegistry().dispatchResult(
                    editor.requestCode, Activity.RESULT_OK, (Intent) null));

            assertEquals("Maya Rivera", ((TextView) details.findViewById(R.id.name)).getText().toString());
            assertEquals(Activity.RESULT_OK, shadowOf(details).getResultCode());
        }
    }

    @Test
    public void aGroupCanAddItsUnsavedParticipantWithoutSelectingAnotherNumber() {
        TelephonyTestSetup.register(context, ContactsContract.AUTHORITY,
                new SavedContacts("+14155550135", "Maya Okafor"));
        try (ActivityController<InfoActivity> controller = open("+14155550135", "+12025550149")) {
            InfoActivity details = controller.get();
            Button add = rowShowing(details, "202-555-0149").findViewById(R.id.participant_edit);
            assertEquals(context.getString(R.string.info_add_contact), add.getText().toString());
            assertTrue(add.performClick());
            ShadowActivity.IntentForResult editor = shadowOf(details).getNextStartedActivityForResult();
            assertNotNull(editor);
            assertEquals(ContactEditorActivity.class.getName(), editor.intent.getComponent().getClassName());
            assertNull(editor.intent.getData());
            assertEquals("+12025550149", editor.intent.getStringExtra(ContactEditor.ADDRESS));
        }
    }

    @Test
    @Config(minSdk = 30)
    public void theToolbarAndTheDetailsStartBelowTheStatusBar() {
        // From Android 15 the window reaches under the status bar.
        ActivityController<InfoActivity> controller = open("+12025550147");
        InfoActivity activity = controller.get();

        ViewCompat.dispatchApplyWindowInsets(activity.findViewById(android.R.id.content), new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .build());
        ShadowLooper.idleMainLooper();

        View toolbar = activity.findViewById(R.id.toolbar);
        assertEquals(STATUS_BAR, topOf(toolbar));
        assertEquals(STATUS_BAR + toolbar.getHeight(), topOf(activity.findViewById(R.id.info)));
        assertNotNull(((AppBarLayout) activity.findViewById(R.id.appbar)).getStatusBarForeground());
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void theBarsAndCutoutAtTheSidesAreKeptClearOf() {
        // A phone in landscape: the cutout along one side, three-button navigation along the other.
        ActivityController<InfoActivity> controller = open("+12025550147");
        InfoActivity activity = controller.get();
        View row = rowShowing(activity, "202-555-0147");
        int rowLeft = row.getPaddingLeft();
        int rowRight = row.getPaddingRight();

        layOutUnder(activity, Insets.of(CUTOUT, 0, 0, 0), Insets.of(0, 0, NAVIGATION_BAR, 0));

        assertSides(activity.findViewById(R.id.toolbar), CUTOUT, NAVIGATION_BAR);
        assertSides(row, rowLeft + CUTOUT, rowRight + NAVIGATION_BAR);
        assertSides(activity.findViewById(R.id.attachments_heading), CUTOUT, NAVIGATION_BAR);
        assertSides(activity.findViewById(R.id.recycler_view), CUTOUT, NAVIGATION_BAR);
        // The rows still reach both edges of the window, so no band of background shows beside them.
        assertSides(activity.findViewById(R.id.info), 0, 0);
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30, qualifiers = "iw-ldrtl")
    public void aRowKeepsItsWiderPaddingAtTheStartInRightToLeft() {
        ActivityController<InfoActivity> controller = open("+12025550147");
        InfoActivity activity = controller.get();
        View row = rowShowing(activity, "202-555-0147");
        int start = row.getPaddingStart();
        int end = row.getPaddingEnd();
        assertTrue("The layout pads the start more than the end", start > end);
        assertEquals(View.LAYOUT_DIRECTION_RTL, row.getLayoutDirection());

        layOutUnder(activity, Insets.of(CUTOUT, 0, 0, 0), Insets.of(0, 0, NAVIGATION_BAR, 0));

        // The start is on the right, beside the navigation bar.
        assertSides(row, end + CUTOUT, start + NAVIGATION_BAR);
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 30)
    public void thePageScrollsItsEndAboveTheBarBelow() {
        ActivityController<InfoActivity> controller = open("+12025550147");
        InfoActivity activity = controller.get();

        layOutUnder(activity, Insets.NONE, Insets.of(0, 0, 0, NAVIGATION_BAR));

        ViewGroup page = activity.findViewById(R.id.info);
        assertEquals(NAVIGATION_BAR, page.getPaddingBottom());
        assertFalse(page.getClipToPadding());
        controller.pause().stop().destroy();
    }

    /** Lays the screen out under the status bar, the cutout and the navigation bar. */
    private static void layOutUnder(InfoActivity activity, Insets cutout, Insets navigationBar) {
        // From Android 15 the window lays itself out again after it is shown; let that finish first.
        ShadowLooper.idleMainLooper();
        ViewCompat.dispatchApplyWindowInsets(activity.findViewById(android.R.id.content), new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.displayCutout(), cutout)
                .setInsets(WindowInsetsCompat.Type.navigationBars(), navigationBar)
                .build());
        ShadowLooper.idleMainLooper();
    }

    /** Asserts the view's padding on its left and right. */
    private static void assertSides(View view, int left, int right) {
        assertEquals("Left of " + view, left, view.getPaddingLeft());
        assertEquals("Right of " + view, right, view.getPaddingRight());
    }

    /** Where the view's top edge is in the window. */
    private static int topOf(View view) {
        int[] location = new int[2];
        view.getLocationInWindow(location);
        return location[1];
    }

    /** The participant row whose name line contains {@code text}. */
    private static View rowShowing(InfoActivity activity, String text) {
        ViewGroup rows = activity.findViewById(R.id.holder);
        for (int i = 0; i < rows.getChildCount(); i++) {
            TextView name = rows.getChildAt(i).findViewById(R.id.participant_name);
            if (name.getText().toString().contains(text)) return rows.getChildAt(i);
        }
        throw new AssertionError("No row shows " + text);
    }

    /** Opens the details of a conversation with the given numbers. */
    private ActivityController<InfoActivity> open(String... numbers) {
        Text latest = new Text.Builder().addRecipients(context, numbers).message("Hi").build();
        MatrixCursor threads = new MatrixCursor(new String[] {"_id", "thread_id"});
        threads.addRow(new Object[] {latest.getThreadIdAsLong(), latest.getThreadIdAsLong()});
        Thread thread;
        try (Thread.ThreadCursor cursor = new Thread.ThreadCursor(threads, null, Collections.singletonList(latest))) {
            cursor.moveToFirst();
            thread = cursor.getThread();
        }
        Intent intent = new Intent(context, InfoActivity.class).putExtra(MessageActivity.EXTRA_THREAD, thread);
        return Robolectric.buildActivity(InfoActivity.class, intent).setup();
    }

    /** The system's blocked numbers as the default SMS app sees them. */
    private static final class BlockedNumbers extends ContentProvider {
        /** The numbers blocked so far. */
        final Set<String> numbers = new HashSet<>();

        @Override
        public Bundle call(String method, String arg, Bundle extras) {
            Bundle result = new Bundle();
            switch (method) {
                case "can_current_user_block_numbers":
                    result.putBoolean("can_block", true);
                    break;
                case "is_blocked":
                    result.putBoolean("blocked", numbers.contains(arg));
                    break;
                case "unblock":
                    result.putInt("num_deleted", numbers.remove(arg) ? 1 : 0);
                    break;
                default:
                    throw new UnsupportedOperationException(method);
            }
            return result;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            numbers.add(values.getAsString(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER));
            return Uri.withAppendedPath(uri, String.valueOf(numbers.size()));
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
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

        @Override
        public boolean onCreate() {
            return true;
        }
    }

    /** Contacts holding one saved mobile number, found by phone lookup. */
    private static final class SavedContacts extends ContentProvider {
        /** The saved number. */
        private final String number;
        /** Its contact's name. */
        private String name;

        SavedContacts(String number, String name) {
            this.number = number;
            this.name = name;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            String[] columns = {ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.LOOKUP_KEY,
                    ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.NUMBER,
                    ContactsContract.PhoneLookup.TYPE, ContactsContract.PhoneLookup.LABEL};
            MatrixCursor rows = new MatrixCursor(columns);
            if (uri.toString().startsWith(ContactsContract.PhoneLookup.CONTENT_FILTER_URI.toString())
                    && number.equals(uri.getLastPathSegment())) {
                rows.addRow(new Object[] {7, "saved", name, number, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE, null});
            }
            if (projection == null) return rows;
            MatrixCursor asked = new MatrixCursor(projection);
            while (rows.moveToNext()) {
                Object[] row = new Object[projection.length];
                for (int i = 0; i < projection.length; i++) {
                    int column = rows.getColumnIndex(projection[i]);
                    row[i] = column < 0 ? null : rows.getString(column);
                }
                asked.addRow(row);
            }
            return asked;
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

        @Override
        public boolean onCreate() {
            return true;
        }
    }

    /** Answers whether numbers can be blocked at all, and refuses every read and change. */
    private static final class RefusingBlockedNumbers extends ContentProvider {
        /** How many reads and changes were refused. */
        int refused;

        @Override
        public Bundle call(String method, String arg, Bundle extras) {
            if ("can_current_user_block_numbers".equals(method)) {
                Bundle result = new Bundle();
                result.putBoolean("can_block", true);
                return result;
            }
            throw refuse();
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            throw refuse();
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            throw refuse();
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            throw refuse();
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            throw refuse();
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        private SecurityException refuse() {
            refused++;
            return new SecurityException("Caller must be system, default dialer or default SMS app");
        }
    }
}
