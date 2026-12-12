package com.xlythe.sms;

import static android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Looper;
import android.telephony.PhoneStateListener;
import android.telephony.ServiceState;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.view.MenuItem;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.menu.MenuBuilder;
import androidx.appcompat.widget.PopupMenu;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowSubscriptionManager;
import org.robolectric.shadows.ShadowTelephonyManager;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {29, 35, 37})
public class SendSimPickerTest {
    private static final int NONE = INVALID_SUBSCRIPTION_ID;
    private static final SubscriptionInfo FIRST = line(4, 0, "Personal");
    private static final SubscriptionInfo SECOND = line(7, 1, "Work");

    private ActivityController<AppCompatActivity> controller;
    private AppCompatActivity activity;
    private ShadowSubscriptionManager subscriptions;

    @Before public void setUp() {
        Application app = RuntimeEnvironment.getApplication();
        ((ShadowApplication) Shadow.extract(app)).grantPermissions(Manifest.permission.READ_PHONE_STATE);
        controller = Robolectric.buildActivity(AppCompatActivity.class);
        activity = controller.get();
        activity.setTheme(R.style.AppTheme);
        controller.setup();
        LinearLayout actions = new LinearLayout(activity);
        View sim = new View(activity);
        sim.setId(R.id.action_message_sim);
        actions.addView(sim, 60, 48);
        View send = new View(activity);
        send.setId(R.id.action_send);
        actions.addView(send, 48, 48);
        activity.setContentView(actions);
        idle();
        subscriptions = Shadow.extract(activity.getSystemService(SubscriptionManager.class));
        subscriptions.setActiveSubscriptionInfos(FIRST, SECOND);
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(NONE);
    }

    @After public void tearDown() {
        controller.pause().stop().destroy();
    }

    @Test public void serviceWarningFollowsTheSelectedSimAndIgnoresThePreviousListener() {
        TextView banner = new TextView(activity);
        banner.setId(R.id.sms_service_retry_banner);
        activity.setContentView(banner);
        TelephonyManager phone = activity.getSystemService(TelephonyManager.class);
        ShadowTelephonyManager telephony = Shadow.extract(phone);
        telephony.setTelephonyManagerForSubscriptionId(4, phone);
        telephony.setTelephonyManagerForSubscriptionId(7, phone);
        AtomicInteger recent = new AtomicInteger(4);
        SendSimPicker picker = new SendSimPicker(activity, "56", recent::get);
        PhoneStateListener original = telephony.getListener();
        assertNotNull(original);
        ServiceState offline = new ServiceState();
        offline.setStateOff();
        original.onServiceStateChanged(offline);
        assertEquals(View.VISIBLE, banner.getVisibility());
        assertEquals(activity.getString(R.string.send_sim_radio_off, "SIM 1"), banner.getText().toString());

        recent.set(7);
        picker.refreshService();
        PhoneStateListener current = telephony.getListener();
        assertNotNull(current);
        ServiceState online = new ServiceState();
        online.setState(ServiceState.STATE_IN_SERVICE);
        current.onServiceStateChanged(online);
        original.onServiceStateChanged(offline);
        assertEquals(View.GONE, banner.getVisibility());
        offline.setStateOutOfService();
        current.onServiceStateChanged(offline);
        assertEquals(activity.getString(R.string.send_sim_no_service, "SIM 2"), banner.getText().toString());
        picker.setWaitingForService(true);
        current.onServiceStateChanged(online);
        assertEquals(activity.getString(R.string.message_waiting_for_service), banner.getText().toString());
        picker.setWaitingForService(false);
        assertEquals(View.GONE, banner.getVisibility());
    }

    @Test public void automaticUsesTheActiveConversationLineBeforeTheDefault() {
        assertEquals(7, SendSimPicker.resolve(Arrays.asList(FIRST, SECOND), NONE, 7, 4));
        assertEquals(4, SendSimPicker.resolve(Arrays.asList(FIRST, SECOND), NONE, 9, 4));
        assertEquals(NONE, SendSimPicker.resolve(Arrays.asList(FIRST, SECOND), NONE, 9, NONE));
        assertEquals(7, SendSimPicker.resolve(Collections.singletonList(SECOND), NONE, NONE, NONE));
        assertEquals(7, SendSimPicker.resolve(Collections.emptyList(), NONE, 7, NONE));
    }

    @Test public void theSettingsChoiceAppliesToNewMessagesAndKeepsTheExistingConversationRoute() {
        SendSimPicker settings = SendSimPicker.forSettings(activity, () -> {});
        View row = activity.findViewById(R.id.action_message_sim);
        try {
            settings.pickPreference(row);
            assertSame(row, ReflectionHelpers.getField(popup(settings), "mAnchor"));
            choose(popup(settings), 2);
            assertEquals("SIM 2 · Work", settings.preferenceLabel().toString());

            AtomicInteger newRoute = new AtomicInteger(NONE);
            new SendSimPicker(activity, (Bundle) null).send(null, newRoute::set);
            assertEquals(7, newRoute.get());

            AtomicInteger replyRoute = new AtomicInteger(NONE);
            new SendSimPicker(activity, "57", () -> 4).send(null, replyRoute::set);
            assertEquals(4, replyRoute.get());
        } finally {
            activity.getSharedPreferences("conversation_send_sim", 0)
                    .edit().remove("new_message_sim").commit();
        }
    }

    @Test public void aSendWithoutADefaultWaitsForAChoiceAndCancelSendsNothing() {
        SendSimPicker picker = new SendSimPicker(activity, (Bundle) null);
        AtomicInteger sends = new AtomicInteger();
        View sendButton = activity.findViewById(R.id.action_send);
        picker.send(sendButton, id -> sends.incrementAndGet());
        PopupMenu chooser = popup(picker);
        assertSame(sendButton, ReflectionHelpers.getField(chooser, "mAnchor"));
        assertEquals("SIM 2 · Work", chooser.getMenu().getItem(1).getTitle().toString());
        chooser.dismiss();
        idle();
        assertNull(ReflectionHelpers.getField(picker, "picker"));
        assertEquals(0, sends.get());

        picker.send(null, id -> {
            assertEquals(7, id);
            sends.incrementAndGet();
        });
        choose(popup(picker), 1);
        assertEquals(1, sends.get());

        picker.send(null, id -> sends.incrementAndGet());
        assertNotNull(popup(picker));
        assertEquals(1, sends.get());
    }

    @Test public void aConversationRemembersItsLineAndAsksIfItDisappears() {
        SendSimPicker picker = new SendSimPicker(activity, "42", () -> 4);
        picker.pickPreference();
        assertSame(activity.findViewById(R.id.action_message_sim), ReflectionHelpers.getField(popup(picker), "mAnchor"));
        assertTrue(popup(picker).getMenu().getItem(0).isChecked());
        choose(popup(picker), 2);
        SendSimPicker reopened = new SendSimPicker(activity, "42", () -> 4);
        MenuItem item = new MenuBuilder(activity).add(R.string.send_sim_choose);
        reopened.prepareMenu(item);
        assertEquals("SIM 2", item.getTitle().toString());
        AtomicInteger sendFrom = new AtomicInteger(NONE);
        reopened.send(null, sendFrom::set);
        assertEquals(7, sendFrom.get());
        new SendSimPicker(activity, "43", () -> 4).send(null, sendFrom::set);
        assertEquals(4, sendFrom.get());

        subscriptions.setActiveSubscriptionInfos(FIRST);
        sendFrom.set(NONE);
        reopened.send(null, sendFrom::set);
        assertEquals(NONE, sendFrom.get());
        choose(popup(reopened), 0);
        assertEquals(4, sendFrom.get());
        reopened.prepareMenu(item);
        assertEquals("SIM 1", item.getTitle().toString());
        reopened.pickPreference();
        choose(popup(reopened), 0);
        reopened.prepareMenu(item);
        assertFalse(item.isVisible());
    }

    @Test public void aLineRemovedWhileTheChooserIsOpenCannotBeUsed() {
        SendSimPicker picker = new SendSimPicker(activity, (Bundle) null);
        AtomicInteger sendFrom = new AtomicInteger(NONE);
        picker.send(null, sendFrom::set);
        subscriptions.setActiveSubscriptionInfos(FIRST);
        choose(popup(picker), 1);
        assertEquals(NONE, sendFrom.get());
        assertEquals(1, popup(picker).getMenu().size());
        choose(popup(picker), 0);
        assertEquals(4, sendFrom.get());
    }

    @Test public void aNewMessageRemembersItsChoiceAcrossRecreation() {
        SendSimPicker picker = new SendSimPicker(activity, (Bundle) null);
        picker.pickPreference();
        choose(popup(picker), 2);
        Bundle state = new Bundle();
        picker.saveState(state);
        AtomicInteger sendFrom = new AtomicInteger(NONE);
        new SendSimPicker(activity, state).send(null, sendFrom::set);
        assertEquals(7, sendFrom.get());
    }

    @Test public void aDualSimPhoneCanGrantAccessFromTheChooserWithoutSendingEarly() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        assertTrue(Arrays.asList(app.getPackageManager().getPackageInfo(
                app.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions)
                .contains(Manifest.permission.READ_PHONE_STATE));
        ShadowApplication permissions = Shadow.extract(app);
        permissions.denyPermissions(Manifest.permission.READ_PHONE_STATE);
        ShadowTelephonyManager modem = Shadow.extract(activity.getSystemService(TelephonyManager.class));
        modem.setPhoneCount(2);
        modem.setActiveModemCount(2);

        SendSimPicker picker = new SendSimPicker(activity, (Bundle) null);
        MenuItem item = new MenuBuilder(activity).add(R.string.send_sim_choose);
        picker.prepareMenu(item);
        assertTrue(item.isVisible());
        AtomicInteger sendFrom = new AtomicInteger(NONE);
        picker.send(null, sendFrom::set);
        ShadowActivity.PermissionsRequest request = Shadows.shadowOf(activity).getLastRequestedPermission();
        assertNotNull(request);
        assertEquals(Manifest.permission.READ_PHONE_STATE, request.requestedPermissions[0]);
        assertEquals(NONE, sendFrom.get());

        permissions.grantPermissions(Manifest.permission.READ_PHONE_STATE);
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
                new int[] {PackageManager.PERMISSION_GRANTED});
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(32, TimeUnit.MILLISECONDS);
        assertNotNull(popup(picker));
        assertEquals(NONE, sendFrom.get());
        choose(popup(picker), 1);
        assertEquals(7, sendFrom.get());
    }

    private static SubscriptionInfo line(int id, int slot, String name) {
        return ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
                .setId(id).setSimSlotIndex(slot).setDisplayName(name).buildSubscriptionInfo();
    }

    static PopupMenu popup(AppCompatActivity activity) {
        return popup(ReflectionHelpers.<SendSimPicker>getField(activity, "mSendSim"));
    }

    private static PopupMenu popup(SendSimPicker picker) {
        PopupMenu popup = ReflectionHelpers.getField(picker, "picker");
        assertNotNull(popup);
        return popup;
    }

    static void choose(PopupMenu popup, int index) {
        assertTrue(popup.getMenu().performIdentifierAction(popup.getMenu().getItem(index).getItemId(), 0));
        idle();
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
