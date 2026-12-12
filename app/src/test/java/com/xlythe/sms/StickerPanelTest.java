package com.xlythe.sms;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.Process;
import android.os.ResultReceiver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.engine.extension.Extension;
import com.xlythe.engine.extension.Security;
import com.xlythe.sms.fragment.StickerFragment;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;

import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The sticker panel shows Sticker Pack Manager's picker only when it's installed, trusted and
 * working, and the built-in stickers in every other case. Robolectric can't load another app's
 * code, so the manager's panel is a fake handed out in place of ExtensionEngine's loader; finding
 * and trusting the manager is ExtensionEngine's real code.
 */
@RunWith(RobolectricTestRunner.class)
// The manager runs on Android 11 and up; the one test of earlier releases says so.
@Config(minSdk = 30)
public class StickerPanelTest {
    private static final Signature OUR_KEY = new Signature("c0ffee");
    private static final Signature OTHER_KEY = new Signature("0badc0de");

    private final Context app = RuntimeEnvironment.getApplication();

    /** What the manager's panel hands back, its arguments and its receiver; changed per test. */
    private final FakePanel panel = new FakePanel();

    /** The packages the loader was asked to load, one entry per load. */
    private final List<String> loads = new ArrayList<>();

    /** Stickers the listener got, as "uri mimeType". */
    private final List<String> chosen = new ArrayList<>();

    /** How many times the listener was told the panel has nothing to show. */
    private int unavailable;

    /** How many times the listener was told the panel's back arrow was tapped. */
    private int back;

    private final StickerPanel.Listener listener = new StickerPanel.Listener() {
        @Override
        public void onSticker(@NonNull Uri uri, @NonNull String mimeType) {
            chosen.add(uri + " " + mimeType);
        }

        @Override
        public void onUnavailable() {
            unavailable++;
        }

        @Override
        public void onBack() {
            back++;
        }
    };

    @Before
    public void setUp() throws Exception {
        forgetPins();
        StickerPanel.reset();
        StickerPanel.sLoader = (context, found) -> {
            loads.add(found.getPackageName());
            return panel;
        };
        signOurselves(OUR_KEY);
    }

    @After
    public void tearDown() throws Exception {
        StickerPanel.reset();
        forgetPins();
    }

    @Test
    public void withoutTheManagerTheBuiltInStickersShow() {
        assertNull(StickerPanel.create(app, listener));
        assertTrue(loads.isEmpty());
    }

    @Test
    public void aManagerSignedLikeThisAppShowsItsPanel() {
        install(StickerPanel.MANAGER, OUR_KEY);

        assertSame(panel.view, StickerPanel.create(app, listener));
        assertEquals(List.of(StickerPanel.MANAGER), loads);
        assertEquals(StickerPanel.VERSION, panel.args.getInt(StickerPanel.KEY_VERSION));
        assertArrayEquals("It's told what this app can send",
                ComposerImages.MIME_TYPES, panel.args.getStringArray(StickerPanel.KEY_MIME_TYPES));
        assertTrue("It's told its pack row replaces the attachment row", panel.args.getBoolean(StickerPanel.KEY_BACK));
    }

    @Test
    public void aManagerSignedWithAnotherKeyIsIgnored() {
        install(StickerPanel.MANAGER, OTHER_KEY);

        assertNull(StickerPanel.create(build(false), listener));
        assertNull("Only the pinned debug key is trusted", StickerPanel.create(build(true), listener));
        assertTrue(loads.isEmpty());
    }

    @Test
    public void aDebuggableBuildTrustsTheManagersDebugKey() throws Exception {
        install(StickerPanel.MANAGER, OTHER_KEY);
        Context debug = build(true);

        StickerPanel.trust(debug, new String[0], new String[] {sha256(OTHER_KEY)});

        assertEquals(1, Extension.getApps(debug, StickerPanel.DISCOVERY).size());
    }

    @Test
    public void aReleaseBuildIgnoresTheDebugPins() throws Exception {
        install(StickerPanel.MANAGER, OTHER_KEY);
        Context release = build(false);

        StickerPanel.trust(release, new String[0], new String[] {sha256(OTHER_KEY)});

        assertTrue(Extension.getApps(release, StickerPanel.DISCOVERY).isEmpty());
    }

    @Test
    public void aReleasePinIsTrustedByEveryBuild() throws Exception {
        install(StickerPanel.MANAGER, OTHER_KEY);
        Context release = build(false);

        StickerPanel.trust(release, new String[] {sha256(OTHER_KEY)}, new String[0]);

        assertEquals(1, Extension.getApps(release, StickerPanel.DISCOVERY).size());
    }

    @Test
    public void aPanelThatSpeaksAnotherVersionFallsBack() {
        install(StickerPanel.MANAGER, OUR_KEY);
        panel.view = null;

        assertNull(StickerPanel.create(app, listener));
    }

    @Test
    public void aPanelThatThrowsFallsBackAndIsLoadedAgainNextTime() {
        install(StickerPanel.MANAGER, OUR_KEY);
        panel.failure = new IllegalStateException("Extension was replaced or removed; reload it");

        assertNull(StickerPanel.create(app, listener));
        panel.failure = null;
        assertSame(panel.view, StickerPanel.create(app, listener));
        assertEquals(2, loads.size());
    }

    @Test
    public void aLoadedPanelIsReusedWhileTheManagerIsUnchanged() {
        install(StickerPanel.MANAGER, OUR_KEY);

        StickerPanel.create(app, listener);
        StickerPanel.create(app, listener);

        assertEquals(1, loads.size());
    }

    @Test
    public void aManagerUpdatedSinceTheLastShowIsLoadedAgain() {
        install(StickerPanel.MANAGER, OUR_KEY);
        StickerPanel.create(app, listener);

        panel.current = false;
        FakePanel updated = new FakePanel();
        StickerPanel.sLoader = (context, found) -> {
            loads.add(found.getPackageName());
            return updated;
        };

        assertSame(updated.view, StickerPanel.create(app, listener));
        assertEquals(2, loads.size());
    }

    @Test
    public void aManagerRemovedSinceTheLastShowFallsBack() {
        install(StickerPanel.MANAGER, OUR_KEY);
        StickerPanel.create(app, listener);

        panel.current = false;
        uninstall(StickerPanel.MANAGER);

        assertNull(StickerPanel.create(app, listener));
    }

    @Test
    public void aManagerInstalledWhileRunningShowsOnTheNextShow() {
        assertNull(StickerPanel.create(app, listener));

        install(StickerPanel.MANAGER, OUR_KEY);

        assertSame(panel.view, StickerPanel.create(app, listener));
    }

    @Test
    @Config(minSdk = 24, maxSdk = 29)
    public void beforeAndroid11TheBuiltInStickersShow() {
        install(StickerPanel.MANAGER, OUR_KEY);

        assertNull(StickerPanel.create(app, listener));
        assertTrue(loads.isEmpty());
    }

    @Test
    public void aChosenStickerReachesTheListener() {
        new StickerPanel.Receiver(listener).send(StickerPanel.RESULT_STICKER,
                sticker(Uri.parse("content://com.xlythe.stickers.manager.panel/sticker/1"), "image/gif"));
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(List.of("content://com.xlythe.stickers.manager.panel/sticker/1 image/gif"), chosen);
    }

    @Test
    public void aResultInAnotherVersionIsIgnored() {
        Bundle result = sticker(Uri.parse("content://com.xlythe.stickers.manager.panel/sticker/1"), "image/gif");
        result.putInt(StickerPanel.KEY_VERSION, StickerPanel.VERSION + 1);

        new StickerPanel.Receiver(listener).send(StickerPanel.RESULT_STICKER, result);
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(chosen.isEmpty());
    }

    @Test
    public void aStickerThatIsntContentIsIgnored() {
        new StickerPanel.Receiver(listener).send(StickerPanel.RESULT_STICKER,
                sticker(Uri.parse("file:///data/data/com.xlythe.sms/databases/mmssms.db"), "image/png"));
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(chosen.isEmpty());
    }

    @Test
    public void aPanelWithNothingToShowSaysSo() {
        Bundle result = new Bundle();
        result.putInt(StickerPanel.KEY_VERSION, StickerPanel.VERSION);

        new StickerPanel.Receiver(listener).send(StickerPanel.RESULT_UNAVAILABLE, result);
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(1, unavailable);
    }

    @Test
    public void theBackArrowReachesTheListener() {
        Bundle result = new Bundle();
        result.putInt(StickerPanel.KEY_VERSION, StickerPanel.VERSION);

        new StickerPanel.Receiver(listener).send(StickerPanel.RESULT_BACK, result);
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(1, back);
    }

    @Test
    public void aBackArrowInAnotherVersionIsIgnored() {
        Bundle result = new Bundle();
        result.putInt(StickerPanel.KEY_VERSION, StickerPanel.VERSION + 1);

        new StickerPanel.Receiver(listener).send(StickerPanel.RESULT_BACK, result);
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(0, back);
    }

    @Test
    public void theManagersPanelHidesTheAttachmentRow() {
        install(StickerPanel.MANAGER, OUR_KEY);
        HostActivity host = Robolectric.buildActivity(HostActivity.class).setup().get();

        showStickerTab(host);

        assertEquals(List.of(true), host.rowHidden);
    }

    @Test
    public void theBuiltInStickersLeaveTheAttachmentRow() {
        HostActivity host = Robolectric.buildActivity(HostActivity.class).setup().get();

        showStickerTab(host);

        assertEquals(List.of(), host.rowHidden);
    }

    @Test
    public void thePanelGivingUpBringsTheAttachmentRowBack() {
        install(StickerPanel.MANAGER, OUR_KEY);
        HostActivity host = Robolectric.buildActivity(HostActivity.class).setup().get();
        ViewGroup tab = showStickerTab(host);

        Bundle result = new Bundle();
        result.putInt(StickerPanel.KEY_VERSION, StickerPanel.VERSION);
        panel.receiver.send(StickerPanel.RESULT_UNAVAILABLE, result);
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(List.of(true, false), host.rowHidden);
        assertTrue(tab.getChildAt(0).findViewById(R.id.content) instanceof RecyclerView);
    }

    @Test
    public void theBackArrowClosesTheStickers() {
        install(StickerPanel.MANAGER, OUR_KEY);
        HostActivity host = Robolectric.buildActivity(HostActivity.class).setup().get();
        showStickerTab(host);

        Bundle result = new Bundle();
        result.putInt(StickerPanel.KEY_VERSION, StickerPanel.VERSION);
        panel.receiver.send(StickerPanel.RESULT_BACK, result);
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(1, host.closed);
    }

    @Test
    public void closingTheStickerTabBringsTheAttachmentRowBack() {
        install(StickerPanel.MANAGER, OUR_KEY);
        HostActivity host = Robolectric.buildActivity(HostActivity.class).setup().get();
        showStickerTab(host);

        host.getSupportFragmentManager().beginTransaction()
                .remove(host.getSupportFragmentManager().getFragments().get(0)).commitNow();

        assertEquals(List.of(true, false), host.rowHidden);
    }

    @Test
    public void theStickerTabShowsTheManagersPanel() {
        install(StickerPanel.MANAGER, OUR_KEY);

        ViewGroup tab = showStickerTab();

        assertSame(panel.view, tab.getChildAt(0));
    }

    @Test
    public void theStickerTabShowsTheBuiltInStickersWithoutTheManager() {
        ViewGroup tab = showStickerTab();

        assertTrue(tab.getChildAt(0).findViewById(R.id.content) instanceof RecyclerView);
    }

    @Test
    public void theStickerTabSwitchesToTheBuiltInStickersWhenThePanelGivesUp() {
        install(StickerPanel.MANAGER, OUR_KEY);
        ViewGroup tab = showStickerTab();

        Bundle result = new Bundle();
        result.putInt(StickerPanel.KEY_VERSION, StickerPanel.VERSION);
        panel.receiver.send(StickerPanel.RESULT_UNAVAILABLE, result);
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(1, tab.getChildCount());
        assertTrue(tab.getChildAt(0).findViewById(R.id.content) instanceof RecyclerView);
    }

    /** The sticker tab's content, in a screen of its own. */
    private ViewGroup showStickerTab() {
        return showStickerTab(Robolectric.buildActivity(FragmentActivity.class).setup().get());
    }

    /** The sticker tab's content, in {@code activity}. */
    private ViewGroup showStickerTab(FragmentActivity activity) {
        FrameLayout container = new FrameLayout(activity);
        container.setId(View.generateViewId());
        activity.setContentView(container);
        StickerFragment fragment = new StickerFragment();
        activity.getSupportFragmentManager().beginTransaction().add(container.getId(), fragment).commitNow();
        View view = fragment.getView();
        assertNotNull(view);
        return (ViewGroup) view;
    }

    private static Bundle sticker(Uri uri, String mimeType) {
        Bundle result = new Bundle();
        result.putInt(StickerPanel.KEY_VERSION, StickerPanel.VERSION);
        result.putParcelable(StickerPanel.KEY_URI, uri);
        result.putString(StickerPanel.KEY_MIME_TYPE, mimeType);
        return result;
    }

    /** This app, as a build with or without the debuggable flag. */
    private Context build(boolean debuggable) {
        ApplicationInfo info = new ApplicationInfo(app.getApplicationInfo());
        info.flags = debuggable
                ? info.flags | ApplicationInfo.FLAG_DEBUGGABLE
                : info.flags & ~ApplicationInfo.FLAG_DEBUGGABLE;
        return new ContextWrapper(app) {
            @Override
            public ApplicationInfo getApplicationInfo() {
                return info;
            }
        };
    }

    /** Signs the package with one key, the way the running release reports it. */
    private static void sign(PackageInfo info, Signature signature) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            info.signatures = new Signature[] {signature};
            return;
        }
        info.signingInfo = Shadow.newInstanceOf(SigningInfo.class);
        shadowOf(info.signingInfo).setSignatures(new Signature[] {signature});
    }

    private void signOurselves(Signature signature) {
        sign(shadowOf(app.getPackageManager()).getInternalMutablePackageInfo(app.getPackageName()), signature);
    }

    /** Installs an app, in a process of its own, that offers a sticker panel. */
    private void install(String packageName, Signature signature) {
        ApplicationInfo application = new ApplicationInfo();
        application.packageName = packageName;
        application.uid = Process.myUid() + 1;
        PackageInfo info = new PackageInfo();
        info.packageName = packageName;
        sign(info, signature);
        info.applicationInfo = application;
        shadowOf(app.getPackageManager()).installPackage(info);

        ResolveInfo registration = new ResolveInfo();
        registration.activityInfo = new ActivityInfo();
        registration.activityInfo.packageName = packageName;
        registration.activityInfo.name = packageName + ".panel.StickerPanelRegistration";
        registration.activityInfo.applicationInfo = application;
        registration.activityInfo.exported = true;
        registration.nonLocalizedLabel = "Sticker Pack Manager";
        shadowOf(app.getPackageManager()).addResolveInfoForIntent(discovery(), registration);
    }

    private void uninstall(String packageName) {
        shadowOf(app.getPackageManager()).removeResolveInfosForIntent(discovery(), packageName);
        shadowOf(app.getPackageManager()).removePackage(packageName);
    }

    private static Intent discovery() {
        return new Intent(StickerPanel.DISCOVERY + Extension.ACTION_EXTENSION);
    }

    private static String sha256(Signature signature) throws NoSuchAlgorithmException {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    /** ExtensionEngine keeps pins for the life of the process, so each test starts without any. */
    private static void forgetPins() throws ReflectiveOperationException {
        Field pins = Security.class.getDeclaredField("allowedCertificates");
        pins.setAccessible(true);
        ((Set<?>) pins.get(null)).clear();
    }

    /** A screen with an attachment row, which records what the sticker tab asks of it. */
    public static final class HostActivity extends FragmentActivity implements StickerFragment.Host {
        /** Each call to hide (true) or show (false) the attachment row, in order. */
        final List<Boolean> rowHidden = new ArrayList<>();

        /** How many times the sticker tab asked to be closed. */
        int closed;

        @Override
        public void setAttachmentRowHidden(boolean hidden) {
            rowHidden.add(hidden);
        }

        @Override
        public void closeStickers() {
            closed++;
        }

        @Override
        public void sendAttachment(com.xlythe.textmanager.text.Attachment attachment, View origin) {}
    }

    /** Stands in for the manager's panel class. */
    private final class FakePanel implements StickerPanel.Panel {
        /** What it returns: null, as from a panel that speaks another version. */
        @Nullable
        View view = new View(app);

        /** Thrown from the call instead, if set. */
        @Nullable
        RuntimeException failure;

        /** False once the manager is "updated or removed". */
        boolean current = true;

        /** The arguments of the last call. */
        Bundle args;

        /** The receiver of the last call. */
        ResultReceiver receiver;

        @Override
        public boolean isCurrent() {
            return current;
        }

        @Nullable
        @Override
        public Object getStickerPanel(@NonNull Context host, @NonNull Bundle args, @NonNull ResultReceiver receiver) {
            this.args = args;
            this.receiver = receiver;
            if (failure != null) throw failure;
            return view;
        }
    }
}
