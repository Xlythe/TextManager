package com.xlythe.sms;

import static android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Looper;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.view.MenuItem;
import android.widget.ListView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.menu.MenuBuilder;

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
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowSubscriptionManager;
import org.robolectric.shadows.ShadowTelephonyManager;

import java.util.Arrays;
import java.util.Collections;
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
        subscriptions = Shadow.extract(activity.getSystemService(SubscriptionManager.class));
        subscriptions.setActiveSubscriptionInfos(FIRST, SECOND);
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(NONE);
    }

    @After public void tearDown() {
        controller.pause().stop().destroy();
    }

    @Test public void automaticUsesTheActiveConversationLineBeforeTheDefault() {
        assertEquals(7, SendSimPicker.resolve(Arrays.asList(FIRST, SECOND), NONE, 7, 4));
        assertEquals(4, SendSimPicker.resolve(Arrays.asList(FIRST, SECOND), NONE, 9, 4));
        assertEquals(NONE, SendSimPicker.resolve(Arrays.asList(FIRST, SECOND), NONE, 9, NONE));
        assertEquals(7, SendSimPicker.resolve(Collections.singletonList(SECOND), NONE, NONE, NONE));
        assertEquals(7, SendSimPicker.resolve(Collections.emptyList(), NONE, 7, NONE));
    }

    @Test public void aSendWithoutADefaultWaitsForAChoiceAndCancelSendsNothing() {
        SendSimPicker picker = new SendSimPicker(activity, (Bundle) null);
        AtomicInteger sends = new AtomicInteger();
        picker.send(id -> sends.incrementAndGet());
        AlertDialog chooser = dialog();
        assertEquals("SIM 2 · Work", chooser.getListView().getAdapter().getItem(1).toString());
        chooser.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        idle();
        assertEquals(0, sends.get());

        picker.send(id -> {
            assertEquals(7, id);
            sends.incrementAndGet();
        });
        choose(1);
        assertEquals(1, sends.get());

        picker.send(id -> sends.incrementAndGet());
        assertTrue(dialog().isShowing());
        assertEquals(1, sends.get());
    }

    @Test public void aConversationRemembersItsLineAndAsksIfItDisappears() {
        SendSimPicker picker = new SendSimPicker(activity, "42", () -> 4);
        picker.pickPreference();
        choose(2);
        SendSimPicker reopened = new SendSimPicker(activity, "42", () -> 4);
        MenuItem item = new MenuBuilder(activity).add(R.string.send_sim_choose);
        reopened.prepareMenu(item);
        assertEquals("SIM 2", item.getTitle().toString());
        AtomicInteger sendFrom = new AtomicInteger(NONE);
        reopened.send(sendFrom::set);
        assertEquals(7, sendFrom.get());
        new SendSimPicker(activity, "43", () -> 4).send(sendFrom::set);
        assertEquals(4, sendFrom.get());

        subscriptions.setActiveSubscriptionInfos(FIRST);
        sendFrom.set(NONE);
        reopened.send(sendFrom::set);
        assertEquals(NONE, sendFrom.get());
        choose(0);
        assertEquals(4, sendFrom.get());
        reopened.prepareMenu(item);
        assertEquals("SIM 1", item.getTitle().toString());
        reopened.pickPreference();
        choose(0);
        reopened.prepareMenu(item);
        assertFalse(item.isVisible());
    }

    @Test public void aLineRemovedWhileTheChooserIsOpenCannotBeUsed() {
        SendSimPicker picker = new SendSimPicker(activity, (Bundle) null);
        AtomicInteger sendFrom = new AtomicInteger(NONE);
        picker.send(sendFrom::set);
        subscriptions.setActiveSubscriptionInfos(FIRST);
        choose(1);
        assertEquals(NONE, sendFrom.get());
        assertEquals(1, dialog().getListView().getCount());
        choose(0);
        assertEquals(4, sendFrom.get());
    }

    @Test public void aNewMessageRemembersItsChoiceAcrossRecreation() {
        SendSimPicker picker = new SendSimPicker(activity, (Bundle) null);
        picker.pickPreference();
        choose(2);
        Bundle state = new Bundle();
        picker.saveState(state);
        AtomicInteger sendFrom = new AtomicInteger(NONE);
        new SendSimPicker(activity, state).send(sendFrom::set);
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
        picker.send(sendFrom::set);
        ShadowActivity.PermissionsRequest request = Shadows.shadowOf(activity).getLastRequestedPermission();
        assertNotNull(request);
        assertEquals(Manifest.permission.READ_PHONE_STATE, request.requestedPermissions[0]);
        assertEquals(NONE, sendFrom.get());

        permissions.grantPermissions(Manifest.permission.READ_PHONE_STATE);
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
                new int[] {PackageManager.PERMISSION_GRANTED});
        idle();
        assertTrue(dialog().isShowing());
        assertEquals(NONE, sendFrom.get());
        choose(1);
        assertEquals(7, sendFrom.get());
    }

    private static SubscriptionInfo line(int id, int slot, String name) {
        return ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
                .setId(id).setSimSlotIndex(slot).setDisplayName(name).buildSubscriptionInfo();
    }

    private static AlertDialog dialog() {
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private static void choose(int index) {
        ListView lines = dialog().getListView();
        lines.performItemClick(null, index, lines.getAdapter().getItemId(index));
        idle();
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
