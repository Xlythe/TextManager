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
import android.telephony.PhoneStateListener;
import android.telephony.ServiceState;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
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
    private static final String NEW_MESSAGE = "new_message_sim";

    private final AppCompatActivity activity;
    @Nullable private final SubscriptionManager subscriptions;
    @Nullable private final String threadId;
    private final IntSupplier conversationSim;
    private final SharedPreferences preferences;
    private final ActivityResultLauncher<String> phonePermission;
    @Nullable private final Runnable settingsChanged;
    private final SubscriptionManager.OnSubscriptionsChangedListener listener =
            new SubscriptionManager.OnSubscriptionsChangedListener() {
                @Override public void onSubscriptionsChanged() {
                    refreshService();
                    activity.invalidateOptionsMenu();
                    if (settingsChanged != null) settingsChanged.run();
                }
            };
    @Nullable private final TextView serviceBanner;
    @Nullable private TelephonyManager watchedPhone;
    @Nullable private PhoneStateListener serviceListener;
    private int watchedId = INVALID_SUBSCRIPTION_ID;
    private boolean waitingForService;
    @Nullable private CharSequence serviceWarning;
    private int selected;
    private boolean listening;
    @Nullable private Runnable afterPermission;
    @Nullable private PopupMenu picker;

    SendSimPicker(AppCompatActivity activity, @Nullable Bundle state) {
        this(activity, null, () -> INVALID_SUBSCRIPTION_ID, initialPreference(activity, state), null);
    }

    SendSimPicker(AppCompatActivity activity, String threadId, IntSupplier conversationSim) {
        this(activity, threadId, conversationSim, INVALID_SUBSCRIPTION_ID, null);
    }

    static SendSimPicker forSettings(AppCompatActivity activity, Runnable changed) {
        return new SendSimPicker(activity, null, () -> INVALID_SUBSCRIPTION_ID, INVALID_SUBSCRIPTION_ID, changed);
    }

    private SendSimPicker(AppCompatActivity activity, @Nullable String threadId,
            IntSupplier conversationSim, int selected, @Nullable Runnable settingsChanged) {
        this.activity = activity;
        serviceBanner = activity.findViewById(R.id.sms_service_retry_banner);
        this.threadId = threadId;
        this.conversationSim = conversationSim;
        this.selected = selected;
        this.settingsChanged = settingsChanged;
        preferences = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        subscriptions = activity.getSystemService(SubscriptionManager.class);
        phonePermission = activity.getActivityResultRegistry().register(
                STATE + "_permission", new ActivityResultContracts.RequestPermission(), this::permissionResult);
        activity.getLifecycle().addObserver(this);
    }

    @Override public void onStart(@NonNull LifecycleOwner owner) {
        observeSubscriptions();
        refreshService();
        activity.invalidateOptionsMenu();
        if (settingsChanged != null) settingsChanged.run();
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
        stopWatchingService();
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
                || (!canReadSims() && hasMultipleModems(activity)));
        int route = resolve(lines, preference, conversationSim.getAsInt(), defaultSim());
        SubscriptionInfo line = find(lines, route);
        item.setTitle(line == null ? activity.getText(R.string.send_sim_choose) : shortLabel(line));
        MenuItemCompat.setContentDescription(item, line == null
                ? activity.getText(R.string.send_sim_choose) : lineLabel(line));
    }

    void pickPreference() {
        pickPreference(null);
    }

    void pickPreference(@Nullable View origin) {
        if (!canReadSims()) {
            requestPhonePermission(() -> pickPreference(origin));
            return;
        }
        List<SubscriptionInfo> lines = activeSims();
        if (settingsChanged == null && lines.size() < 2 && preference() < 0) {
            Toast.makeText(activity, R.string.send_sim_one_line, Toast.LENGTH_SHORT).show();
        } else {
            showPicker(lines, origin, null);
        }
    }

    CharSequence preferenceLabel() {
        int preferred = preference();
        if (preferred < 0) return activity.getText(R.string.send_sim_automatic);
        SubscriptionInfo line = find(activeSims(), preferred);
        return line == null ? activity.getText(R.string.settings_sim_unavailable) : lineLabel(line);
    }

    void send(@Nullable View origin, IntConsumer send) {
        int preferred = preference();
        int recent = conversationSim.getAsInt();
        int systemDefault = defaultSim();
        if (!canReadSims() && hasMultipleModems(activity)
                && (preferred >= 0 || (recent < 0 && systemDefault < 0))) {
            requestPhonePermission(() -> send(origin, send));
            return;
        }
        List<SubscriptionInfo> lines = activeSims();
        int route = resolve(lines, preferred, recent, systemDefault);
        if (route >= 0 || lines.isEmpty()) {
            send.accept(route);
        } else {
            showPicker(lines, origin, subscriptionId -> {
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
            refreshService();
            activity.invalidateOptionsMenu();
            if (continuation != null) {
                // Wait for the toolbar to rebuild before opening a menu anchored to one of its items.
                activity.getWindow().getDecorView().postOnAnimation(() -> {
                    if (activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)
                            && canReadSims()) continuation.run();
                });
            }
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
    static boolean hasMultipleModems(Context activity) {
        TelephonyManager phone = activity.getSystemService(TelephonyManager.class);
        if (phone == null) return false;
        try {
            return (Build.VERSION.SDK_INT >= 30 ? phone.getActiveModemCount() : phone.getPhoneCount()) > 1;
        } catch (SecurityException | UnsupportedOperationException unavailable) {
            return false;
        }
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

    private void showPicker(List<SubscriptionInfo> lines, @Nullable View origin, @Nullable IntConsumer send) {
        if ((lines.isEmpty() && (settingsChanged == null || send != null)) || activity.isFinishing()
                || !activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)
                || picker != null) return;
        View anchor = anchor(origin);
        if (!canAnchor(anchor)) return;
        PopupMenu popup = new PopupMenu(activity, anchor, Gravity.END);
        int preferred = preference();
        int itemId = 1;
        if (send == null) {
            popup.getMenu().add(0, itemId++, 0, R.string.send_sim_automatic)
                    .setCheckable(true)
                    .setChecked(preferred == INVALID_SUBSCRIPTION_ID)
                    .setOnMenuItemClickListener(item -> {
                        remember(INVALID_SUBSCRIPTION_ID);
                        return true;
                    });
        }
        for (SubscriptionInfo line : lines) {
            popup.getMenu().add(0, itemId++, 0, lineLabel(line))
                    .setCheckable(send == null)
                    .setChecked(send == null && preferred == line.getSubscriptionId())
                    .setOnMenuItemClickListener(item -> {
                        dismissPicker();
                        select(line, origin, send);
                        return true;
                    });
        }
        if (send == null) popup.getMenu().setGroupCheckable(0, true, true);
        picker = popup;
        popup.setOnDismissListener(closed -> {
            if (picker == closed) picker = null;
        });
        popup.show();
    }

    private View anchor(@Nullable View origin) {
        if (canAnchor(origin)) return origin;
        if (origin != null && origin.getId() != View.NO_ID) {
            View replacement = activity.findViewById(origin.getId());
            if (canAnchor(replacement)) return replacement;
        }
        View sim = activity.findViewById(R.id.action_message_sim);
        if (canAnchor(sim)) return sim;
        View toolbar = activity.findViewById(R.id.toolbar);
        return canAnchor(toolbar) ? toolbar : activity.findViewById(android.R.id.content);
    }

    private static boolean canAnchor(@Nullable View view) {
        return view != null && view.isAttachedToWindow() && view.isShown();
    }

    private void dismissPicker() {
        PopupMenu previous = picker;
        picker = null;
        if (previous != null) previous.dismiss();
    }

    private void select(SubscriptionInfo line, @Nullable View origin, @Nullable IntConsumer send) {
        List<SubscriptionInfo> lines = activeSims();
        int id = line.getSubscriptionId();
        if (find(lines, id) == null) {
            showPicker(lines, origin, send);
            return;
        }
        if (send == null) remember(id);
        else send.accept(id);
    }

    private int preference() {
        if (settingsChanged != null) return newMessagePreference(activity);
        return threadId == null ? selected : preferences.getInt(threadId, INVALID_SUBSCRIPTION_ID);
    }

    private static int newMessagePreference(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(NEW_MESSAGE, INVALID_SUBSCRIPTION_ID);
    }

    private static int initialPreference(Context context, @Nullable Bundle state) {
        int fallback = newMessagePreference(context);
        return state == null ? fallback : state.getInt(STATE, fallback);
    }

    private void remember(int id) {
        if (settingsChanged != null) {
            preferences.edit().putInt(NEW_MESSAGE, id).apply();
            settingsChanged.run();
        } else if (threadId == null) {
            selected = id;
        } else if (id == INVALID_SUBSCRIPTION_ID) {
            preferences.edit().remove(threadId).apply();
        } else {
            preferences.edit().putInt(threadId, id).apply();
        }
        refreshService();
        activity.invalidateOptionsMenu();
    }

    void setWaitingForService(boolean waiting) {
        waitingForService = waiting;
        renderServiceBanner();
    }

    private void renderServiceBanner() {
        if (serviceBanner == null) return;
        CharSequence message = waitingForService
                ? activity.getText(R.string.message_waiting_for_service) : serviceWarning;
        serviceBanner.setText(message);
        serviceBanner.setVisibility(TextUtils.isEmpty(message) ? View.GONE : View.VISIBLE);
    }

    // Listen on the same subscription Send would choose. A carrier may route SMS over Wi-Fi,
    // so lack of cellular service is an advisory and Android still decides the send result.
    @android.annotation.SuppressLint("MissingPermission") // canReadSims checks READ_PHONE_STATE.
    @SuppressWarnings("deprecation")
    void refreshService() {
        if (serviceBanner == null || !activity.getLifecycle().getCurrentState()
                .isAtLeast(Lifecycle.State.STARTED)) return;
        try {
            // The service callback can be available even without permission to list every SIM.
            List<SubscriptionInfo> lines = canReadSims() ? subscriptions.getActiveSubscriptionInfoList() : null;
            int preferred = preference();
            int recent = conversationSim.getAsInt();
            int systemDefault = defaultSim();
            int route = lines != null ? resolve(lines, preferred, recent, systemDefault)
                    : preferred >= 0 ? preferred : recent >= 0 ? recent : systemDefault;
            SubscriptionInfo line = lines == null ? null : find(lines, route);
            if (route < 0 || (lines != null && line == null)) {
                stopWatchingService();
                if (lines != null && lines.isEmpty()) serviceWarning = activity.getText(R.string.send_sim_missing);
                else if (preferred >= 0) serviceWarning = activity.getText(R.string.send_sim_unavailable);
                renderServiceBanner();
                return;
            }
            if (watchedId == route) return;
            stopWatchingService();
            TelephonyManager phone = activity.getSystemService(TelephonyManager.class);
            if (phone == null) return;
            watchedPhone = phone.createForSubscriptionId(route);
            if (watchedPhone == null) return;
            watchedId = route;
            CharSequence label = line == null ? activity.getText(R.string.send_sim_label) : shortLabel(line);
            serviceListener = new PhoneStateListener() {
                @Override public void onServiceStateChanged(ServiceState state) {
                    if (serviceListener != this) return;
                    int warning = serviceWarningFor(state);
                    serviceWarning = warning == 0 ? null : activity.getString(warning, label);
                    renderServiceBanner();
                }
            };
            watchedPhone.listen(serviceListener, PhoneStateListener.LISTEN_SERVICE_STATE);
        } catch (SecurityException | IllegalStateException | UnsupportedOperationException unavailable) {
            stopWatchingService();
        }
    }

    private static int serviceWarningFor(@Nullable ServiceState state) {
        if (state == null) return 0;
        switch (state.getState()) {
            case ServiceState.STATE_POWER_OFF:
                return R.string.send_sim_radio_off;
            case ServiceState.STATE_OUT_OF_SERVICE:
            case ServiceState.STATE_EMERGENCY_ONLY:
                return R.string.send_sim_no_service;
            default:
                return 0;
        }
    }

    @SuppressWarnings("deprecation")
    private void stopWatchingService() {
        PhoneStateListener previous = serviceListener;
        serviceListener = null;
        watchedId = INVALID_SUBSCRIPTION_ID;
        serviceWarning = null;
        renderServiceBanner();
        if (watchedPhone != null && previous != null) {
            try {
                watchedPhone.listen(previous, PhoneStateListener.LISTEN_NONE);
            } catch (SecurityException | IllegalStateException | UnsupportedOperationException ignored) {
                // The SIM or its permission disappeared. Late callbacks are ignored above.
            }
        }
        watchedPhone = null;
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
        return subscriptions != null && hasPhoneAccess(activity);
    }

    static boolean hasPhoneAccess(Context context) {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
                == PackageManager.PERMISSION_GRANTED;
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
