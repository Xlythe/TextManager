package com.xlythe.sms;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.util.Log;
import android.view.View;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.os.BundleCompat;

import com.xlythe.engine.extension.App;
import com.xlythe.engine.extension.Extension;
import com.xlythe.engine.extension.Security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Sticker Pack Manager's sticker picker, shown in the sticker panel in place of the built-in
 * stickers when it's installed and trusted.
 *
 * <p>It comes through ExtensionEngine: the picker's code runs in this process and hands back a
 * View. Only framework types cross (a Context, a Bundle and a ResultReceiver), so this app never
 * links against the manager. Every failure returns null, and the built-in stickers show instead:
 * no manager, one that isn't trusted, one that speaks another version or throws, and Android
 * before 11, which the manager doesn't run on.
 *
 * <p>The picker's row of packs takes the place of the attachment row while it shows, so it leads
 * with a back arrow, and tapping that closes it.
 *
 * <p>Because the picker's code is loaded here, Android ends this app's process whenever the
 * manager is updated or removed after a panel was shown.
 */
public final class StickerPanel {
    /** Tags this class's log lines. */
    private static final String TAG = "StickerPanel";

    /** The app that offers the panel, and the only one the pins below are for. */
    @VisibleForTesting
    static final String MANAGER = "com.xlythe.stickers.manager";

    /** ExtensionEngine adds ".EXTENSION" to this to find the apps that offer a panel. */
    @VisibleForTesting
    static final String DISCOVERY = "com.xlythe.STICKER_PANEL";

    /** The method the panel's class answers with its View. */
    private static final String METHOD = "getStickerPanel";

    /** The contract version this app speaks. A panel that speaks another returns no View. */
    @VisibleForTesting
    static final int VERSION = 1;

    /** Int: the contract version, in the arguments and in every result. */
    @VisibleForTesting
    static final String KEY_VERSION = "version";

    /** String array: the MIME types this app can send, so the panel offers only those. */
    @VisibleForTesting
    static final String KEY_MIME_TYPES = "mimeTypes";

    /** Boolean: this app hides its attachment row for the panel's, so the panel leads with a back arrow. */
    @VisibleForTesting
    static final String KEY_BACK = "back";

    /** Uri: the chosen sticker, readable by this app. */
    @VisibleForTesting
    static final String KEY_URI = "uri";

    /** String: the chosen sticker's MIME type. */
    @VisibleForTesting
    static final String KEY_MIME_TYPE = "mimeType";

    /** Result: a sticker was chosen. */
    @VisibleForTesting
    static final int RESULT_STICKER = 1;

    /** Result: the panel has nothing to show, or lost its stickers. */
    @VisibleForTesting
    static final int RESULT_UNAVAILABLE = 2;

    /** Result: the panel's back arrow was tapped. */
    @VisibleForTesting
    static final int RESULT_BACK = 3;

    /**
     * SHA-256 of the manager's Play app-signing certificate, for a manager signed differently
     * from this app. Empty until it's known, so a release build trusts only a manager it shares a
     * signature with, and otherwise shows its own stickers.
     */
    private static final String[] RELEASE_PINS = {};

    /**
     * SHA-256 of the manager's debug certificate: Sticker Pack Manager's debug signing key on the
     * owner's machine, which isn't the default debug key this app's debug builds use. Only a
     * debuggable build of this app trusts it.
     */
    private static final String[] DEBUG_PINS = {
            "2cdddc63d353228ef5e040afc6ea6f9af2d962fed8ce02e7ecbb5aa8f24de700"};

    /** Where the panel's choices go. */
    public interface Listener {
        /** A sticker was chosen: a content Uri this app can read, and its MIME type. */
        @MainThread
        void onSticker(@NonNull Uri uri, @NonNull String mimeType);

        /** The panel has nothing to show; show the built-in stickers. */
        @MainThread
        void onUnavailable();

        /** The panel's back arrow was tapped: close the panel and show the attachment row again. */
        @MainThread
        void onBack();
    }

    /** A loaded panel extension. */
    @VisibleForTesting
    interface Panel {
        /** False once the manager is updated or removed; then it has to be loaded again. */
        boolean isCurrent();

        /** The panel's View, or null if it can't make one. */
        @MainThread
        @Nullable
        Object getStickerPanel(@NonNull Context host, @NonNull Bundle args, @NonNull ResultReceiver receiver);
    }

    /** Loads a panel extension from a trusted app. */
    @VisibleForTesting
    interface Loader {
        @MainThread
        @Nullable
        Panel load(@NonNull Context context, @NonNull App app);
    }

    /** Loads panels through ExtensionEngine. Tests, which can't load another app's code, replace it. */
    @VisibleForTesting
    static Loader sLoader = StickerPanel::loadExtension;

    /** The panel loaded last. It's reused while the manager is unchanged, so a show costs no reload. */
    @Nullable
    private static Panel sPanel;

    private StickerPanel() {}

    /** Forgets the loaded panel and loads through ExtensionEngine again. */
    @VisibleForTesting
    @MainThread
    static void reset() {
        sPanel = null;
        sLoader = StickerPanel::loadExtension;
    }

    /**
     * The manager's sticker picker, sized by whatever holds it, or null to show the built-in
     * stickers. A manager installed, updated or removed since the last call is picked up here.
     *
     * @param host the screen's context: the picker takes its theme and reads stickers as this app
     */
    @MainThread
    @Nullable
    public static View create(@NonNull Context host, @NonNull Listener listener) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null;
        Panel panel = sPanel;
        if (panel == null || !panel.isCurrent()) {
            sPanel = panel = find(host);
            if (panel == null) return null;
        }
        Bundle args = new Bundle();
        args.putInt(KEY_VERSION, VERSION);
        args.putStringArray(KEY_MIME_TYPES, ComposerImages.MIME_TYPES);
        args.putBoolean(KEY_BACK, true);
        Object view;
        try {
            view = panel.getStickerPanel(host, args, new Receiver(listener));
        } catch (RuntimeException | LinkageError e) {
            // Its code failed, or it changed between the check and the call. Load it again next time.
            Log.w(TAG, "The sticker panel failed", e);
            sPanel = null;
            return null;
        }
        return view instanceof View ? (View) view : null;
    }

    /** The pins this build trusts: the debug pins only when it's debuggable. */
    @VisibleForTesting
    static String[] pins(boolean debuggable, String[] release, String[] debug) {
        List<String> pins = new ArrayList<>(Arrays.asList(release));
        if (debuggable) pins.addAll(Arrays.asList(debug));
        return pins.toArray(new String[0]);
    }

    /** Lets ExtensionEngine trust a manager signed with one of {@code pins}. */
    @VisibleForTesting
    static void trust(Context context, String[] release, String[] debug) {
        boolean debuggable = (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        for (String pin : pins(debuggable, release, debug)) {
            Security.addAllowedSigningCertificate(MANAGER, pin);
        }
    }

    /** The first trusted app's panel, or null. */
    @MainThread
    @Nullable
    private static Panel find(Context context) {
        trust(context, RELEASE_PINS, DEBUG_PINS);
        for (App app : Extension.getApps(context, DISCOVERY)) {
            Panel panel = sLoader.load(context, app);
            if (panel != null) return panel;
        }
        return null;
    }

    @MainThread
    @Nullable
    private static Panel loadExtension(@NonNull Context context, @NonNull App app) {
        try {
            return new ExtensionPanel(Extension.getExtension(context, app));
        } catch (Extension.InvalidExtensionException | RuntimeException | LinkageError e) {
            Log.w(TAG, "Unable to load the sticker panel from " + app.getPackageName(), e);
            return null;
        }
    }

    /** Calls the panel's class. ExtensionEngine keeps invoke protected, so a subclass opens it. */
    private static final class ExtensionPanel extends Extension implements Panel {
        ExtensionPanel(Extension extension) {
            super(extension);
        }

        @MainThread
        @Nullable
        @Override
        public Object getStickerPanel(@NonNull Context host, @NonNull Bundle args, @NonNull ResultReceiver receiver) {
            // ExtensionEngine returns null if the panel's method throws.
            return invoke(METHOD,
                    new ReflectionPair<>(Context.class, host),
                    new ReflectionPair<>(Bundle.class, args),
                    new ReflectionPair<>(ResultReceiver.class, receiver));
        }
    }

    /** Hands the panel's results to the listener, on the main thread. */
    @VisibleForTesting
    static final class Receiver extends ResultReceiver {
        /** Gets results that speak this app's version and carry what they should. */
        private final Listener mListener;

        Receiver(Listener listener) {
            super(new Handler(Looper.getMainLooper()));
            mListener = listener;
        }

        @MainThread
        @Override
        protected void onReceiveResult(int resultCode, @Nullable Bundle resultData) {
            if (resultData == null || resultData.getInt(KEY_VERSION) != VERSION) return;
            if (resultCode == RESULT_STICKER) {
                Uri uri = BundleCompat.getParcelable(resultData, KEY_URI, Uri.class);
                String mimeType = resultData.getString(KEY_MIME_TYPE);
                if (uri == null || mimeType == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) return;
                mListener.onSticker(uri, mimeType);
            } else if (resultCode == RESULT_UNAVAILABLE) {
                mListener.onUnavailable();
            } else if (resultCode == RESULT_BACK) {
                mListener.onBack();
            }
        }
    }
}
