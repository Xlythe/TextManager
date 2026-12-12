package com.xlythe.sms;

import static android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.view.MenuItem;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.MenuItemCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Collections;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** Chooses the subscription for a new send, before anything is added to the provider. */
final class SendSimPicker implements DefaultLifecycleObserver {
    private static final String PREFS = "conversation_send_sim";
    private static final String STATE = "send_sim_subscription";

    private final AppCompatActivity activity;
    @Nullable private final SubscriptionManager subscriptions;
    @Nullable private final String threadId;
    private final IntSupplier conversationSim;
    private final SharedPreferences preferences;
    private final ActivityResultLauncher<String> phonePermission;
    private final SubscriptionManager.OnSubscriptionsChangedListener listener =
            new SubscriptionManager.OnSubscriptionsChangedListener() {
                @Override public void onSubscriptionsChanged() {
                    activity.invalidateOptionsMenu();
                }
            };
    private int selected;
    private boolean listening;
    @Nullable private Runnable afterPermission;
    @Nullable private AlertDialog dialog;

    SendSimPicker(AppCompatActivity activity, @Nullable Bundle state) {
        this(activity, null, () -> INVALID_SUBSCRIPTION_ID,
                state == null ? INVALID_SUBSCRIPTION_ID : state.getInt(STATE, INVALID_SUBSCRIPTION_ID));
    }

    SendSimPicker(AppCompatActivity activity, String threadId, IntSupplier conversationSim) {
        this(activity, threadId, conversationSim, INVALID_SUBSCRIPTION_ID);
    }

    private SendSimPicker(AppCompatActivity activity, @Nullable String threadId,
            IntSupplier conversationSim, int selected) {
        this.activity = activity;
        this.threadId = threadId;
        this.conversationSim = conversationSim;
        this.selected = selected;
        preferences = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        subscriptions = activity.getSystemService(SubscriptionManager.class);
        phonePermission = activity.getActivityResultRegistry().register(
                STATE + "_permission", new ActivityResultContracts.RequestPermission(), this::permissionResult);
        activity.getLifecycle().addObserver(this);
    }

    @Override public void onStart(@NonNull LifecycleOwner owner) {
        observeSubscriptions();
        activity.invalidateOptionsMenu();
    }

    @SuppressWarnings("deprecation")
    private void observeSubscriptions() {
        if (!listening && canReadSims()) {
            try {
                if (Build.VERSION.SDK_INT >= 30) {
                    subscriptions.addOnSubscriptionsChangedListener(activity.getMainExecutor(), listener);
                } else {
                    subscriptions.addOnSubscriptionsChangedListener(listener);
                }
                listening = true;
            } catch (SecurityException | UnsupportedOperationException ignored) {
                // A permission or the telephony service can disappear while the screen is open.
            }
        }
    }

    @Override public void onStop(@NonNull LifecycleOwner owner) {
        if (listening) {
            subscriptions.removeOnSubscriptionsChangedListener(listener);
            listening = false;
        }
        dismissPicker();
    }

    @Override public void onDestroy(@NonNull LifecycleOwner owner) {
        phonePermission.unregister();
    }

    void saveState(Bundle state) {
        state.putInt(STATE, selected);
    }

    void prepareMenu(MenuItem item) {
        List<SubscriptionInfo> lines = activeSims();
        int preference = preference();
        item.setVisible(lines.size() > 1 || (!lines.isEmpty() && preference >= 0)
                || (!canReadSims() && hasMultipleModems()));
        int route = resolve(lines, preference, conversationSim.getAsInt(), defaultSim());
        SubscriptionInfo line = find(lines, route);
        item.setTitle(line == null ? activity.getText(R.string.send_sim_choose) : shortLabel(line));
        MenuItemCompat.setContentDescription(item, line == null
                ? activity.getText(R.string.send_sim_choose) : lineLabel(line));
    }

    void pickPreference() {
        if (!canReadSims()) {
            requestPhonePermission(this::pickPreference);
            return;
        }
        List<SubscriptionInfo> lines = activeSims();
        if (lines.size() < 2 && preference() < 0) {
            Toast.makeText(activity, R.string.send_sim_one_line, Toast.LENGTH_SHORT).show();
        } else {
            showPicker(lines, null);
        }
    }

    void send(IntConsumer send) {
        int preferred = preference();
        int recent = conversationSim.getAsInt();
        int systemDefault = defaultSim();
        if (!canReadSims() && hasMultipleModems()
                && (preferred >= 0 || (recent < 0 && systemDefault < 0))) {
            requestPhonePermission(() -> send(send));
            return;
        }
        List<SubscriptionInfo> lines = activeSims();
        int route = resolve(lines, preferred, recent, systemDefault);
        if (route >= 0 || lines.isEmpty()) {
            send.accept(route);
        } else {
            showPicker(lines, subscriptionId -> {
                // Confirm a replacement for a line that was explicitly selected and is now gone.
                if (preferred >= 0) remember(subscriptionId);
                send.accept(subscriptionId);
            });
        }
    }

    private void requestPhonePermission(Runnable onGranted) {
        if (afterPermission != null || activity.isFinishing()
                || !activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return;
        afterPermission = onGranted;
        phonePermission.launch(Manifest.permission.READ_PHONE_STATE);
    }

    private void permissionResult(boolean granted) {
        Runnable continuation = afterPermission;
        afterPermission = null;
        if (!activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return;
        if (granted) {
            observeSubscriptions();
            activity.invalidateOptionsMenu();
            if (continuation != null && canReadSims()) continuation.run();
        } else if (!activity.shouldShowRequestPermissionRationale(Manifest.permission.READ_PHONE_STATE)) {
            new MaterialAlertDialogBuilder(activity)
                    .setMessage(R.string.send_sim_phone_permission)
                    .setPositiveButton(R.string.settings, (dialog, which) -> activity.startActivity(
                            new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", activity.getPackageName(), null))))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }
    }

    @SuppressWarnings("deprecation")
    private boolean hasMultipleModems() {
        TelephonyManager phone = activity.getSystemService(TelephonyManager.class);
        if (phone == null) return false;
        return (Build.VERSION.SDK_INT >= 30 ? phone.getActiveModemCount() : phone.getPhoneCount()) > 1;
    }

    /**
     * Automatic replies keep using the conversation's latest line while it's active.
     * An unavailable explicit choice, or multiple lines with no default, needs confirmation.
     */
    static int resolve(List<SubscriptionInfo> lines, int preferred, int recent, int systemDefault) {
        if (lines.isEmpty()) return preferred >= 0 ? preferred : recent;
        if (preferred >= 0) {
            return find(lines, preferred) != null ? preferred : INVALID_SUBSCRIPTION_ID;
        }
        if (find(lines, recent) != null) return recent;
        if (find(lines, systemDefault) != null) return systemDefault;
        return lines.size() == 1 ? lines.get(0).getSubscriptionId() : INVALID_SUBSCRIPTION_ID;
    }

    private void showPicker(List<SubscriptionInfo> lines, @Nullable IntConsumer send) {
        if (lines.isEmpty() || activity.isFinishing()
                || !activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)
                || dialog != null) return;
        boolean automaticAvailable = send == null;
        int preferred = preference();
        int offset = automaticAvailable ? 1 : 0;
        CharSequence[] labels = new CharSequence[lines.size() + offset];
        int checked = -1;
        if (automaticAvailable) {
            labels[0] = activity.getText(R.string.send_sim_automatic);
            if (preferred == INVALID_SUBSCRIPTION_ID) checked = 0;
        }
        for (int i = 0; i < lines.size(); i++) {
            SubscriptionInfo line = lines.get(i);
            labels[i + offset] = lineLabel(line);
            if (automaticAvailable && line.getSubscriptionId() == preferred) checked = i + offset;
        }
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.send_sim_title)
                .setNegativeButton(android.R.string.cancel, null);
        if (automaticAvailable) {
            builder.setSingleChoiceItems(labels, checked, (window, index) -> {
                dismissPicker();
                if (index == 0) remember(INVALID_SUBSCRIPTION_ID);
                else select(lines.get(index - 1), null);
            });
        } else {
            builder.setItems(labels, (window, index) -> {
                dismissPicker();
                select(lines.get(index), send);
            });
        }
        dialog = builder.create();
        dialog.setOnDismissListener(window -> {
            if (dialog == window) dialog = null;
        });
        dialog.show();
    }

    private void dismissPicker() {
        AlertDialog previous = dialog;
        dialog = null;
        if (previous != null) previous.dismiss();
    }

    private void select(SubscriptionInfo line, @Nullable IntConsumer send) {
        List<SubscriptionInfo> lines = activeSims();
        int id = line.getSubscriptionId();
        if (find(lines, id) == null) {
            showPicker(lines, send);
            return;
        }
        if (send == null) remember(id);
        else send.accept(id);
    }

    private int preference() {
        return threadId == null ? selected : preferences.getInt(threadId, INVALID_SUBSCRIPTION_ID);
    }

    private void remember(int id) {
        if (threadId == null) {
            selected = id;
        } else if (id == INVALID_SUBSCRIPTION_ID) {
            preferences.edit().remove(threadId).apply();
        } else {
            preferences.edit().putInt(threadId, id).apply();
        }
        activity.invalidateOptionsMenu();
    }

    private List<SubscriptionInfo> activeSims() {
        if (canReadSims()) {
            try {
                List<SubscriptionInfo> lines = subscriptions.getActiveSubscriptionInfoList();
                if (lines != null) return lines;
            } catch (SecurityException | UnsupportedOperationException ignored) {
                // Keep the existing route if the device can't report its active lines.
            }
        }
        return Collections.emptyList();
    }

    private boolean canReadSims() {
        return subscriptions != null && ContextCompat.checkSelfPermission(
                activity, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
    }

    private int defaultSim() {
        if (subscriptions != null) {
            try {
                return SubscriptionManager.getDefaultSmsSubscriptionId();
            } catch (UnsupportedOperationException ignored) {
                // Devices without telephony have no default SMS subscription.
            }
        }
        return INVALID_SUBSCRIPTION_ID;
    }

    @Nullable
    private static SubscriptionInfo find(List<SubscriptionInfo> lines, int id) {
        for (SubscriptionInfo line : lines) {
            if (line.getSubscriptionId() == id) return line;
        }
        return null;
    }

    private CharSequence shortLabel(SubscriptionInfo line) {
        int slot = line.getSimSlotIndex();
        if (slot >= 0) return activity.getString(R.string.send_sim_slot, slot + 1);
        return TextUtils.isEmpty(line.getDisplayName())
                ? activity.getText(R.string.send_sim_label) : line.getDisplayName();
    }

    private CharSequence lineLabel(SubscriptionInfo line) {
        CharSequence label = shortLabel(line);
        CharSequence name = line.getDisplayName();
        return TextUtils.isEmpty(name) || TextUtils.equals(name, label)
                ? label : activity.getString(R.string.send_sim_named, label, name);
    }
}
