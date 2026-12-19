package com.xlythe.messaging.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.Process;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.widget.FrameLayout;
import android.widget.ImageView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import com.xlythe.sms.R;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSigningInfo;

/** What the theme manager serves is checked, and read off the main thread, before it's shown. */
@RunWith(RobolectricTestRunner.class)
// Robolectric decodes real pictures from API 26.
@Config(application = Application.class, minSdk = 26)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MessagingThemeTest {
  // The certificate this app is signed with here
  private static final Signature APP_CERT = new Signature(new byte[] {1});
  // A certificate that's neither this app's nor pinned
  private static final Signature STRANGER_CERT = new Signature(new byte[] {9});
  // A theme's id
  private static final String CAPOO = "capoo";
  // Another theme's id
  private static final String LAUNDRY = "laundry";
  // The colour roles a theme in the manager's catalog has
  private static final String[] ROLES = {"background", "surface", "primary", "onPrimary", "text",
          "secondaryText", "chatBackground", "incoming", "outgoing", "onIncoming", "onOutgoing", "accent",
          "onAccent", "composer", "composerText", "divider", "statusBar"};

  private final Application context = RuntimeEnvironment.getApplication();
  // Whether any file was read from the manager on the main thread
  private final AtomicBoolean readOnMain = new AtomicBoolean();
  // How many times the catalog was read
  private final AtomicInteger catalogReads = new AtomicInteger();
  // The manager's record of the app-wide theme
  private Selections selections;

  @Test
  public void staleObserverCannotRefreshAStoppedOrRestartedScreen() throws Exception {
    installManager(APP_CERT);
    serveCatalog(new JSONArray().put(theme(CAPOO)));
    try (ActivityController<InPlaceScreen> controller = Robolectric.buildActivity(InPlaceScreen.class).setup()) {
      InPlaceScreen screen = controller.get();
      awaitWorker();
      android.database.ContentObserver old = org.robolectric.util.ReflectionHelpers.getField(screen, "selectionObserver");
      assertNotNull(old);
      controller.pause().stop();
      selections.appWide = CAPOO;
      old.onChange(false);
      awaitWorker();
      assertNull(screen.messagingTheme());

      controller.restart().start().resume();
      awaitWorker();
      assertEquals(CAPOO, screen.messagingTheme().id);
      selections.appWide = null;
      old.onChange(false);
      awaitWorker();
      assertEquals(CAPOO, screen.messagingTheme().id);
      context.getContentResolver().notifyChange(MessagingTheme.SELECTIONS, null);
      ShadowLooper.idleMainLooper();
      awaitWorker();
      assertNull(screen.messagingTheme());
    }
  }

  @Before
  public void setUp() throws Exception {
    MessagingTheme.reset();
    PackageInfo app = shadowOf(context.getPackageManager()).getInternalMutablePackageInfo(context.getPackageName());
    app.applicationInfo.uid = Process.myUid();
    sign(app, APP_CERT);
  }

  @After
  public void tearDown() throws Exception {
    MessagingTheme.reset();
  }

  @Test
  public void aColourThatIsNotOneTakesTheAppsColourForItsRole() throws Exception {
    installManager(APP_CERT);
    JSONObject capoo = theme(CAPOO);
    capoo.getJSONObject("colors").put("primary", "not a colour").put("statusBar", "").put("accent", 12)
            .put("onPrimary", "#12").remove("divider");
    serveCatalog(new JSONArray().put(capoo));

    MessagingTheme theme = MessagingTheme.installed(context).get(0);

    assertEquals(appColor(android.R.attr.colorPrimary), theme.color("primary"));
    assertEquals(appColor(android.R.attr.statusBarColor), theme.color("statusBar"));
    assertEquals(appColor(android.R.attr.colorAccent), theme.color("accent"));
    assertEquals(appColor(android.R.attr.textColorSecondary), theme.color("divider"));
    // Text on the bar reads on it.
    assertTrue(ColorUtils.calculateContrast(theme.color("onPrimary"),
            ColorUtils.setAlphaComponent(theme.color("primary"), 255)) >= 4.5);
    // The colours that parse are the theme's.
    assertEquals(Color.parseColor("#336699"), theme.color("surface"));
  }

  @Test
  public void aMalformedCatalogHasNoThemes() throws Exception {
    installManager(APP_CERT);
    // Nested far deeper than the parser's stack goes.
    char[] deep = new char[200_000];
    Arrays.fill(deep, '[');
    serve("messaging-themes/catalog.json", new String(deep).getBytes(StandardCharsets.US_ASCII));
    assertTrue(MessagingTheme.installed(context).isEmpty());
    assertNull(MessagingTheme.selected(context, -1));

    // Cut short.
    MessagingTheme.reset();
    serve("messaging-themes/catalog.json", "[{\"id\": \"capoo\", \"title\"".getBytes(StandardCharsets.UTF_8));
    assertTrue(MessagingTheme.installed(context).isEmpty());

    // A theme without its colours.
    MessagingTheme.reset();
    JSONObject colourless = theme(CAPOO);
    colourless.remove("colors");
    serveCatalog(new JSONArray().put(colourless));
    assertTrue(MessagingTheme.installed(context).isEmpty());
  }

  @Test
  public void aCatalogTheManagerCantServeYetIsAskedForAgain() throws Exception {
    installManager(APP_CERT);
    selections.appWide = CAPOO;
    // The manager fails partway through the catalog, as it can while it starts.
    serveBroken("messaging-themes/catalog.json");
    assertTrue(MessagingTheme.installed(context).isEmpty());

    serveCatalog(new JSONArray().put(theme(CAPOO)));
    MessagingTheme theme = MessagingTheme.selected(context, -1);
    assertNotNull(theme);
    assertEquals(CAPOO, theme.id);
  }

  @Test
  public void anImageTooLongToReadIsLeftOutAndOneTooLargeIsDecodedSmaller() throws Exception {
    installManager(APP_CERT);
    JSONObject capoo = theme(CAPOO);
    capoo.getJSONObject("assets")
            .put("header", "messaging-themes/capoo/header.png")
            .put("composer", "messaging-themes/capoo/composer.png")
            .put("camera", "messaging-themes/capoo/camera.png");
    serveCatalog(new JSONArray().put(capoo));
    // A wallpaper far larger than the screen.
    serve("messaging-themes/capoo/wallpaper.png", png(2400, 2400));
    // A picture padded out past what's read.
    byte[] padded = Arrays.copyOf(png(8, 8), MessagingTheme.MAX_IMAGE_BYTES + 1);
    serve("messaging-themes/capoo/header.png", padded);
    // Not a picture at all.
    serve("messaging-themes/capoo/composer.png", "not a picture".getBytes(StandardCharsets.UTF_8));
    serve("messaging-themes/capoo/camera.png", png(24, 24));
    selections.appWide = CAPOO;

    MessagingTheme theme = MessagingTheme.selected(context, -1);

    assertNotNull(theme);
    assertNull(theme.image(context, "header"));
    assertNull(theme.image(context, "composer"));
    assertNotNull(theme.image(context, "camera"));
    Bitmap wallpaper = ((BitmapDrawable) theme.image(context, "background")).getBitmap();
    int screen = Math.max(context.getResources().getDisplayMetrics().widthPixels,
            context.getResources().getDisplayMetrics().heightPixels);
    assertTrue("decoded smaller", wallpaper.getWidth() < 2400);
    assertTrue("still covers the screen", wallpaper.getWidth() >= screen);
    assertTrue("no more than twice the screen", wallpaper.getWidth() < 2 * screen);

    // A picture larger than its byte budget is sampled down until it fits.
    Bitmap capped = MessagingTheme.decode(
            context, "messaging-themes/capoo/wallpaper.png", 2400, 2400, 1_000_000);
    assertNotNull(capped);
    assertTrue("within the byte budget", capped.getByteCount() <= 1_000_000);
  }

  @Test
  public void aManagerSignedWithAnUnpinnedCertificateShowsNoThemes() throws Exception {
    installManager(STRANGER_CERT);
    serveCatalog(new JSONArray().put(theme(CAPOO)));
    selections.appWide = CAPOO;

    assertTrue(MessagingTheme.installed(context).isEmpty());
    assertNull(MessagingTheme.selected(context, -1));
    assertEquals("the catalog isn't read", 0, catalogReads.get());
    assertEquals("the manager isn't asked", 0, selections.calls.get());
  }

  @Test
  public void aConversationsChoiceComesFirstThenNoneThenTheAppWideThemeAndNothingWithoutTheManager()
          throws Exception {
    installManager(APP_CERT);
    serveCatalog(new JSONArray().put(theme(CAPOO)).put(theme(LAUNDRY)));
    selections.appWide = LAUNDRY;
    long thread = 7;

    // Without a choice of its own, a conversation takes the app-wide theme.
    assertEquals(LAUNDRY, MessagingTheme.selected(context, thread).id);
    assertEquals(LAUNDRY, MessagingTheme.cached(context, thread).id);

    // Its own choice comes first, from the manager and from memory.
    MessagingTheme.chooseConversation(context, thread, CAPOO);
    assertEquals(CAPOO, MessagingTheme.selected(context, thread).id);
    assertEquals(CAPOO, MessagingTheme.cached(context, thread).id);

    // A conversation that chose no theme has none, whatever the app-wide theme.
    MessagingTheme.chooseConversation(context, thread, MessagingTheme.NO_THEME);
    assertNull(MessagingTheme.selected(context, thread));
    assertNull(MessagingTheme.cached(context, thread));

    // A choice that's no longer installed gives way to the app-wide theme.
    MessagingTheme.chooseConversation(context, thread, "uninstalled");
    assertEquals(LAUNDRY, MessagingTheme.selected(context, thread).id);
    assertEquals(LAUNDRY, MessagingTheme.cached(context, thread).id);

    // A screen without a conversation takes the app-wide theme.
    MessagingTheme.chooseConversation(context, thread, CAPOO);
    assertEquals(LAUNDRY, MessagingTheme.selected(context, -1).id);
    assertEquals(LAUNDRY, MessagingTheme.cached(context, -1).id);

    // Without the manager, nothing has a theme.
    shadowOf(context.getPackageManager()).deletePackage(MessagingTheme.MANAGER);
    assertNull(MessagingTheme.selected(context, thread));
    assertNull(MessagingTheme.cached(context, thread));
    assertNull(MessagingTheme.cached(context, -1));
  }

  @Test
  public void aScreenNeverAsksTheManagerOnTheMainThread() throws Exception {
    installManager(APP_CERT);
    serveCatalog(new JSONArray().put(theme(CAPOO)));
    serve("messaging-themes/capoo/wallpaper.png", png(16, 16));
    selections.appWide = CAPOO;

    ActivityController<InPlaceScreen> controller = Robolectric.buildActivity(InPlaceScreen.class).setup();
    awaitWorker();

    assertFalse("nothing is read on the main thread", readOnMain.get());
    assertFalse("the manager isn't called on the main thread", selections.calledOnMain.get());
    assertTrue(selections.calls.get() > 0);
    // The theme goes on once it's loaded.
    assertEquals(CAPOO, controller.get().messagingTheme().id);

    // A screen opened again shows it from memory from its first frame.
    ActivityController<InPlaceScreen> again = Robolectric.buildActivity(InPlaceScreen.class).create();
    assertEquals(CAPOO, again.get().messagingTheme().id);
    awaitWorker();
    assertFalse(readOnMain.get());
    assertFalse(selections.calledOnMain.get());
    again.destroy();
    controller.pause().stop().destroy();
  }

  @Test
  public void aComposerActionUsesTheThemesButtonAndForegroundTogether() throws Exception {
    installManager(APP_CERT);
    JSONObject entry = theme(CAPOO);
    int accent = 0xff492869;
    entry.getJSONObject("colors").put("accent", "#492869").put("onAccent", "#ffffff");
    serveCatalog(new JSONArray().put(entry));
    selections.appWide = CAPOO;

    try (ActivityController<InPlaceScreen> controller = Robolectric.buildActivity(InPlaceScreen.class).setup()) {
      InPlaceScreen screen = controller.get();
      FrameLayout actions = new FrameLayout(screen);
      actions.setId(R.id.composer_action);
      ImageView send = new ImageView(screen);
      send.setId(R.id.send);
      send.setBackgroundResource(R.drawable.conversation_composer_action);
      actions.addView(send);
      screen.setContentView(actions);
      awaitWorker();

      assertEquals(accent, send.getBackgroundTintList().getDefaultColor());
      assertEquals(Color.WHITE, send.getImageTintList().getDefaultColor());
    }
  }

  /** A themed screen that puts on a theme that loads late in place, as a call does. */
  public static class InPlaceScreen extends ThemedMessagingActivity {
    @Override protected void onLateMessagingTheme() {
      applyMessagingTheme();
    }
  }

  /** Runs what's waiting on the manager's worker, then what it handed the main thread. */
  private static void awaitWorker() throws Exception {
    MessagingTheme.WORKER.submit(() -> {}).get(30, TimeUnit.SECONDS);
    ShadowLooper.idleMainLooper();
  }

  /** The app's own colour for a theme attribute. */
  private int appColor(int attribute) {
    ContextThemeWrapper themed = new ContextThemeWrapper(context, context.getApplicationInfo().theme);
    TypedValue value = new TypedValue();
    assertTrue(themed.getTheme().resolveAttribute(attribute, value, true));
    return value.resourceId != 0 ? ContextCompat.getColorStateList(themed, value.resourceId).getDefaultColor() : value.data;
  }

  /** Installs a manager signed with the certificate, with its record of the app-wide theme. */
  private void installManager(Signature certificate) {
    PackageInfo manager = new PackageInfo();
    manager.packageName = MessagingTheme.MANAGER;
    manager.lastUpdateTime = 1;
    manager.applicationInfo = new ApplicationInfo();
    manager.applicationInfo.packageName = MessagingTheme.MANAGER;
    manager.applicationInfo.uid = 12345;
    manager.providers = new ProviderInfo[] {
            provider(manager, MessagingTheme.SELECTIONS.getAuthority()),
            provider(manager, MessagingTheme.MANAGER + ".FileProvider")};
    sign(manager, certificate);
    shadowOf(context.getPackageManager()).installPackage(manager);
    selections = new Selections();
    selections.attachInfo(context, manager.providers[0]);
    ShadowContentResolver.registerProviderInternal(MessagingTheme.SELECTIONS.getAuthority(), selections);
  }

  private static ProviderInfo provider(PackageInfo owner, String authority) {
    ProviderInfo provider = new ProviderInfo();
    provider.authority = authority;
    provider.packageName = owner.packageName;
    provider.name = owner.packageName + ".Provider";
    provider.applicationInfo = owner.applicationInfo;
    provider.exported = true;
    return provider;
  }

  private static void sign(PackageInfo info, Signature certificate) {
    info.signatures = new Signature[] {certificate};
    if (Build.VERSION.SDK_INT >= 28) {
      info.signingInfo = new SigningInfo();
      ShadowSigningInfo signing = Shadow.extract(info.signingInfo);
      signing.setSignatures(new Signature[] {certificate});
    }
  }

  /** A theme as the manager's catalog has it, with a wallpaper. */
  private static JSONObject theme(String id) throws JSONException {
    JSONObject colors = new JSONObject();
    for (String role : ROLES) colors.put(role, "#336699");
    return new JSONObject().put("id", id).put("title", id).put("artist", "An artist")
            .put("artwork", "messaging-themes/" + id + "/cover.png")
            .put("colors", colors)
            .put("assets", new JSONObject().put("background", "messaging-themes/" + id + "/wallpaper.png"));
  }

  private void serveCatalog(JSONArray catalog) {
    serve("messaging-themes/catalog.json", catalog.toString().getBytes(StandardCharsets.UTF_8));
  }

  /** Has the manager serve the bytes at the path, noting the thread each read is on. */
  private void serve(String path, byte[] data) {
    Uri uri = Uri.parse("content://" + MessagingTheme.MANAGER + ".FileProvider/" + path);
    shadowOf(context.getContentResolver()).registerInputStreamSupplier(uri, () -> {
      if (Looper.myLooper() == Looper.getMainLooper()) readOnMain.set(true);
      if (path.endsWith("catalog.json")) catalogReads.incrementAndGet();
      return new ByteArrayInputStream(data);
    });
  }

  /** Has the manager fail partway through serving the path. */
  private void serveBroken(String path) {
    Uri uri = Uri.parse("content://" + MessagingTheme.MANAGER + ".FileProvider/" + path);
    shadowOf(context.getContentResolver()).registerInputStreamSupplier(uri, () -> new InputStream() {
      @Override public int read() throws IOException {
        throw new IOException("The manager stopped");
      }
    });
  }

  /** A PNG of one colour. */
  private static byte[] png(int width, int height) {
    Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    bitmap.eraseColor(Color.CYAN);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
    bitmap.recycle();
    return out.toByteArray();
  }

  /** The manager's record of the app-wide theme, which notes the thread it's asked on. */
  public static final class Selections extends ContentProvider {
    // The app-wide theme's id, or null for none
    volatile String appWide;
    // How many times it was asked
    final AtomicInteger calls = new AtomicInteger();
    // Whether it was asked on the main thread
    final AtomicBoolean calledOnMain = new AtomicBoolean();

    @Override public Bundle call(String method, String arg, Bundle extras) {
      calls.incrementAndGet();
      if (Looper.myLooper() == Looper.getMainLooper()) calledOnMain.set(true);
      Bundle result = new Bundle();
      result.putString("themeId", appWide);
      return result;
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
  }
}
