package com.xlythe.messaging.theme;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.NinePatch;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.NinePatchDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;

import androidx.annotation.AnyThread;
import androidx.annotation.ColorInt;
import androidx.annotation.MainThread;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;
import androidx.core.content.ContextCompat;
import androidx.core.content.pm.PackageInfoCompat;
import androidx.core.graphics.ColorUtils;

import com.xlythe.engine.extension.Security;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * A conversation theme from the theme manager, which is another app, and the loading of its
 * themes. Every read from the manager runs on {@link #WORKER}, and only a manager signed with a
 * pinned certificate is read. What it serves is checked before it's used: a catalog that doesn't
 * parse has no themes, a colour that isn't one gives way to the app's, an image too long to read
 * is left out, and one larger than the screen is decoded at a fraction of its size.
 */
public final class MessagingTheme {
    /** The app that offers the themes, and the only one the pins below are for. */
    public static final String MANAGER = "com.xlythe.stickers.manager";
    /** The manager's record of the app-wide theme, which notifies of changes to it. */
    public static final Uri SELECTIONS = Uri.parse("content://" + MANAGER + ".messaging-themes");
    /** A conversation's choice of no theme: it keeps the app's look whatever the app-wide theme. */
    public static final String NO_THEME = "none";

    /** The provider ThemeEngine gives the manager, which serves its catalog and images. */
    private static final String ASSETS = MANAGER + ".FileProvider";
    /** The catalog of themes, as a path the manager serves. */
    private static final String CATALOG = "messaging-themes/catalog.json";
    /** The most of the catalog that's read. The manager's is under 600 KB. */
    private static final int MAX_CATALOG_BYTES = 2_000_000;
    /**
     * How deep the catalog's arrays and objects may nest. The manager's nest three deep; one that
     * nested thousands deep would overflow the parser's stack.
     */
    private static final int MAX_CATALOG_DEPTH = 16;
    /** The most of one image that's read. The manager's largest is about 2 MB. */
    @VisibleForTesting
    static final int MAX_IMAGE_BYTES = 8 * 1024 * 1024;
    /** The most a cover takes decoded: a thumbnail, more than any picker row needs. */
    private static final long MAX_COVER_BYTES = 1024 * 1024;
    /** The colour of last resort, for a role neither the theme nor the app has. */
    @ColorInt
    private static final int FALLBACK_COLOR = 0xff202020;

    /**
     * SHA-256 of the manager's APK signing certificate on Google Play: the certificate the sticker
     * panel pins for the same app.
     */
    private static final String[] RELEASE_PINS = {
            "13c7ae296722a1fd49a9a2b86bbf07da778a0dcd702003a2feff4e5aa7c30780"};
    /**
     * SHA-256 of the manager's debug certificate, the debug key the manager is built with on the
     * owner's machine. Only a debuggable build of this app trusts it. A manager signed with the
     * same key as this app is trusted without a pin.
     */
    private static final String[] DEBUG_PINS = {
            "2cdddc63d353228ef5e040afc6ea6f9af2d962fed8ce02e7ecbb5aa8f24de700"};

    /** Runs every read from the manager, one at a time, off the main thread. */
    @VisibleForTesting
    static final ExecutorService WORKER = Executors.newSingleThreadExecutor(work -> {
        Thread thread = new Thread(work, "MessagingTheme");
        thread.setDaemon(true);
        return thread;
    });

    /** Guards the state below, which the worker writes and the main thread reads. */
    private static final Object LOCK = new Object();
    /** The manager's install the catalog was read from, or null if none was. */
    @Nullable
    private static String revision;
    /** The themes the manager offered when last read; none if it wasn't there or isn't trusted. */
    private static List<MessagingTheme> catalog = Collections.emptyList();
    /** The app-wide theme's id when the manager was last asked, or null for none. */
    @Nullable
    private static String appWide;
    /** Themes loaded with their images, by id, counted by their images' bytes. */
    @Nullable
    private static LruCache<String, MessagingTheme> loaded;
    /** Covers decoded for the picker, by path, counted by their bytes. */
    private static final LruCache<String, Bitmap> COVERS = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String path, Bitmap cover) { return cover.getByteCount(); }
    };

    /** The theme's id in the catalog, which conversations' choices name. */
    public final String id;
    /** The theme's name, as the picker shows it. */
    public final String title;
    /** Who made the theme, as the picker shows it. */
    public final String artist;
    /** The app, whose colours stand in for any the theme lacks. */
    private final Context app;
    /** The theme's colours by role: only those that parsed. */
    private final Map<String, Integer> colors;
    /** The paths of the theme's images by role: only those the manager may serve. */
    private final Map<String, String> artwork;
    /** The path of the theme's cover, as the picker shows it. */
    private final String cover;
    /** The theme's images by role, decoded on the worker. A catalog entry has none. */
    private final Map<String, Bitmap> images;

    private MessagingTheme(Context app, JSONObject theme) throws JSONException {
        this.app = app;
        id = theme.getString("id");
        title = theme.getString("title");
        artist = theme.getString("artist");
        cover = theme.getString("artwork");
        colors = colors(theme.getJSONObject("colors"));
        artwork = paths(theme.optJSONObject("assets"));
        images = Collections.emptyMap();
    }

    private MessagingTheme(MessagingTheme entry, Map<String, Bitmap> images) {
        app = entry.app;
        id = entry.id;
        title = entry.title;
        artist = entry.artist;
        cover = entry.cover;
        colors = entry.colors;
        artwork = entry.artwork;
        this.images = images;
    }

    /** The colours that parse, by role. One that doesn't is left out, so the app's stands in. */
    private static Map<String, Integer> colors(JSONObject palette) {
        Map<String, Integer> colors = new HashMap<>();
        for (Iterator<String> roles = palette.keys(); roles.hasNext(); ) {
            String role = roles.next();
            Object value = palette.opt(role);
            if (!(value instanceof String)) continue;
            try {
                colors.put(role, Color.parseColor((String) value));
            } catch (RuntimeException notAColour) {
                // Color.parseColor throws IllegalArgumentException, or for "" an index exception.
            }
        }
        return colors;
    }

    /** The image paths by role, in the catalog's order, leaving out any the manager mayn't serve. */
    private static Map<String, String> paths(@Nullable JSONObject assets) {
        Map<String, String> paths = new LinkedHashMap<>();
        if (assets == null) return paths;
        for (Iterator<String> roles = assets.keys(); roles.hasNext(); ) {
            String role = roles.next();
            Object path = assets.opt(role);
            if (path instanceof String && servable((String) path)) paths.put(role, (String) path);
        }
        return paths;
    }

    /** True for a path under the manager's themes, without any way out of them. */
    private static boolean servable(String path) {
        return path.startsWith("messaging-themes/") && path.matches("[a-zA-Z0-9_./-]+") && !path.contains("..");
    }

    /**
     * Loads the theme for a conversation, or the app-wide theme for -1, with its images, and hands
     * it, or null for the app's own look, to the main thread.
     */
    @AnyThread
    public static void load(Context context, long thread, Consumer<MessagingTheme> then) {
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            MessagingTheme theme = selected(app, thread);
            onMain(() -> then.accept(theme));
        });
    }

    /** Reads the installed themes and hands them to the main thread. */
    @AnyThread
    public static void loadInstalled(Context context, Consumer<List<MessagingTheme>> then) {
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            List<MessagingTheme> themes = installed(app);
            onMain(() -> then.accept(themes));
        });
    }

    /**
     * The theme for a conversation, or the app-wide theme for -1, as far as it's known without the
     * manager: null if it's no theme, or if its catalog or images haven't been loaded yet.
     */
    @MainThread
    @Nullable
    public static MessagingTheme cached(Context context, long thread) {
        List<MessagingTheme> installed;
        String wide;
        LruCache<String, MessagingTheme> themes;
        synchronized (LOCK) {
            installed = catalog;
            wide = appWide;
            themes = loaded;
        }
        // While no theme is known, nothing is read from disk for a screen.
        if (installed.isEmpty() || themes == null) return null;
        String choice = thread < 0 ? null : conversationChoice(context, thread);
        if (NO_THEME.equals(choice)) return null;
        MessagingTheme theme = find(installed, choice);
        if (theme == null) theme = find(installed, wide);
        return theme == null ? null : themes.get(theme.id);
    }

    /** The installed themes as last read, without asking the manager; none until they're read. */
    @MainThread
    public static List<MessagingTheme> cachedInstalled() {
        synchronized (LOCK) {
            return catalog;
        }
    }

    /**
     * The installed themes. The catalog is read again only when the manager is installed or
     * updated; none if the manager isn't there, isn't trusted, or serves a catalog that doesn't
     * parse.
     */
    @WorkerThread
    @VisibleForTesting
    static List<MessagingTheme> installed(Context context) {
        Context app = context.getApplicationContext();
        String current = trustedRevision(app);
        synchronized (LOCK) {
            if (Objects.equals(current, revision)) return catalog;
        }
        byte[] json = current == null ? null : read(app, CATALOG, MAX_CATALOG_BYTES);
        // A catalog the manager can't serve just now, as while it starts, is asked for again next
        // time rather than remembered as none.
        if (current != null && json == null) return Collections.emptyList();
        List<MessagingTheme> themes = current == null ? Collections.emptyList() : parse(app, json);
        // An update between the check and the read could have served another app's catalog, so
        // what was read is kept only if the trusted install is still the one there.
        if (current != null && !current.equals(trustedRevision(app))) return Collections.emptyList();
        synchronized (LOCK) {
            revision = current;
            catalog = themes;
            appWide = null;
            if (loaded != null) loaded.evictAll();
        }
        COVERS.evictAll();
        return themes;
    }

    /**
     * The theme for a conversation, or the app-wide theme for -1, with its images: the
     * conversation's own choice, then the app-wide theme, or null for none. A conversation that
     * chose no theme has none, and nothing has a theme without a trusted manager.
     */
    @WorkerThread
    @VisibleForTesting
    @Nullable
    static MessagingTheme selected(Context context, long thread) {
        Context app = context.getApplicationContext();
        List<MessagingTheme> installed = installed(app);
        if (installed.isEmpty()) return null;
        String choice = thread < 0 ? null : conversationChoice(app, thread);
        if (NO_THEME.equals(choice)) return null;
        MessagingTheme theme = find(installed, choice);
        if (theme == null) {
            String wide = askAppWide(app);
            synchronized (LOCK) {
                appWide = wide;
            }
            theme = find(installed, wide);
        }
        return theme == null ? null : withImages(app, theme);
    }

    @Nullable
    private static MessagingTheme find(List<MessagingTheme> installed, @Nullable String id) {
        if (id == null) return null;
        for (MessagingTheme theme : installed) if (theme.id.equals(id)) return theme;
        return null;
    }

    /** The app-wide theme's id, as the manager has it, or null for none. */
    @WorkerThread
    @Nullable
    private static String askAppWide(Context context) {
        try {
            Bundle result = context.getContentResolver().call(SELECTIONS, "selectedTheme", null, null);
            return result == null ? null : result.getString("themeId");
        } catch (RuntimeException failed) {
            // The manager can be updated or removed between the check and the call, or fail in it.
            return null;
        }
    }

    /** Pins the manager's certificates in this process: the debug one only in a debuggable build. */
    @WorkerThread
    private static void pin(Context context) {
        for (String pin : RELEASE_PINS) Security.addAllowedSigningCertificate(MANAGER, pin);
        if ((context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            for (String pin : DEBUG_PINS) Security.addAllowedSigningCertificate(MANAGER, pin);
        }
    }

    /**
     * The manager's install, as its update time and version, if it's signed with a pinned
     * certificate or this app's own and owns the providers this app reads; otherwise null.
     */
    @WorkerThread
    @Nullable
    private static String trustedRevision(Context context) {
        pin(context);
        try {
            Security.enforceTrustedPackage(context, MANAGER);
        } catch (SecurityException untrusted) {
            return null;
        }
        PackageManager packages = context.getPackageManager();
        for (String authority : new String[] {SELECTIONS.getAuthority(), ASSETS}) {
            ProviderInfo provider = packages.resolveContentProvider(authority, 0);
            if (provider == null || !MANAGER.equals(provider.packageName)) return null;
        }
        try {
            PackageInfo manager = packages.getPackageInfo(MANAGER, 0);
            return manager.lastUpdateTime + "/" + PackageInfoCompat.getLongVersionCode(manager);
        } catch (PackageManager.NameNotFoundException removed) {
            return null;
        }
    }

    /** The themes in a catalog, or none if it doesn't parse or any theme in it is malformed. */
    @WorkerThread
    private static List<MessagingTheme> parse(Context app, @Nullable byte[] json) {
        if (json == null || !shallow(json)) return Collections.emptyList();
        try {
            JSONArray entries = new JSONArray(new String(json, StandardCharsets.UTF_8));
            List<MessagingTheme> themes = new ArrayList<>(entries.length());
            for (int i = 0; i < entries.length(); i++) {
                themes.add(new MessagingTheme(app, entries.getJSONObject(i)));
            }
            return Collections.unmodifiableList(themes);
        } catch (JSONException | RuntimeException malformed) {
            return Collections.emptyList();
        }
    }

    /** True if the JSON's arrays and objects nest no deeper than {@link #MAX_CATALOG_DEPTH}. */
    private static boolean shallow(byte[] json) {
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (byte b : json) {
            if (quoted) {
                if (escaped) escaped = false;
                else if (b == '\\') escaped = true;
                else if (b == '"') quoted = false;
            } else if (b == '"') {
                quoted = true;
            } else if (b == '[' || b == '{') {
                if (++depth > MAX_CATALOG_DEPTH) return false;
            } else if (b == ']' || b == '}') {
                depth--;
            }
        }
        return true;
    }

    /**
     * A file the manager serves. Empty if it's not one the manager may serve or it's longer than the
     * limit, which reading again won't change; null if it can't be read now.
     */
    @WorkerThread
    @Nullable
    private static byte[] read(Context context, String path, int limit) {
        if (!servable(path)) return new byte[0];
        Uri uri = new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(ASSETS)
                .path("/" + path).build();
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) return null;
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int size; (size = input.read(buffer)) != -1; ) {
                if (data.size() + size > limit) return new byte[0];
                data.write(buffer, 0, size);
            }
            return data.toByteArray();
        } catch (IOException | RuntimeException failed) {
            // The manager can be updated or removed mid-read, or fail in its provider.
            return null;
        }
    }

    /** The theme with its images, decoded now or kept from before. */
    @WorkerThread
    private static MessagingTheme withImages(Context app, MessagingTheme theme) {
        LruCache<String, MessagingTheme> themes = loaded(app);
        MessagingTheme kept = themes.get(theme.id);
        if (kept != null) return kept;
        DisplayMetrics screen = app.getResources().getDisplayMetrics();
        // A theme's images together take at most half the cache, so it stays there, and one image
        // two screenfuls, which a wallpaper decoded to cover the screen fits in.
        long budget = themes.maxSize() / 2;
        long perImage = Math.max(2 * screenBytes(app), 8L * 1024 * 1024);
        Map<String, Bitmap> byPath = new HashMap<>();
        Map<String, Bitmap> images = new HashMap<>();
        for (Map.Entry<String, String> art : theme.artwork.entrySet()) {
            String path = art.getValue();
            if (!byPath.containsKey(path)) {
                Bitmap decoded = budget <= 0 ? null : decode(app, path, screen.widthPixels,
                        screen.heightPixels, Math.min(perImage, budget));
                if (decoded != null) budget -= decoded.getByteCount();
                byPath.put(path, decoded);
            }
            Bitmap bitmap = byPath.get(path);
            if (bitmap != null) images.put(art.getKey(), bitmap);
        }
        MessagingTheme withImages = new MessagingTheme(theme, Collections.unmodifiableMap(images));
        themes.put(theme.id, withImages);
        return withImages;
    }

    /** The cache of themes loaded with their images, made for the screen's size when first used. */
    private static LruCache<String, MessagingTheme> loaded(Context app) {
        synchronized (LOCK) {
            if (loaded == null) {
                // Room for six screenfuls, about three themes with wallpapers decoded to fit the
                // screen, but no more than an eighth of the heap.
                long size = Math.min(Runtime.getRuntime().maxMemory() / 8,
                        Math.max(6 * screenBytes(app), 24L * 1024 * 1024));
                loaded = new LruCache<String, MessagingTheme>((int) size) {
                    @Override protected int sizeOf(String id, MessagingTheme theme) {
                        return Math.max(1, theme.imageBytes());
                    }
                };
            }
            return loaded;
        }
    }

    /** The bytes a screenful of pixels takes. */
    private static long screenBytes(Context app) {
        DisplayMetrics screen = app.getResources().getDisplayMetrics();
        return 4L * screen.widthPixels * screen.heightPixels;
    }

    /** The bytes the theme's images take, counting an image two roles share once. */
    private int imageBytes() {
        Map<Bitmap, Boolean> counted = new IdentityHashMap<>();
        int bytes = 0;
        for (Bitmap image : images.values()) {
            if (counted.put(image, Boolean.TRUE) == null) bytes += image.getByteCount();
        }
        return bytes;
    }

    /**
     * An image the manager serves, decoded at the smallest power-of-two fraction of its size that
     * still covers the given width and height, then smaller until it takes no more than the given
     * bytes. A nine-patch's stretch areas are in its own pixels, so it's decoded whole or not at
     * all. Null if it's missing, too long to read, not an image, or too large.
     */
    @WorkerThread
    @VisibleForTesting
    @Nullable
    static Bitmap decode(Context context, String path, int width, int height, long maxBytes) {
        byte[] data = read(context, path, MAX_IMAGE_BYTES);
        if (data == null) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        boolean ninePatch = path.endsWith(".9.png");
        // A portrait image covers the screen held upright, a landscape one the screen on its side.
        boolean portrait = bounds.outWidth <= bounds.outHeight;
        int coverWidth = portrait ? Math.min(width, height) : Math.max(width, height);
        int coverHeight = portrait ? Math.max(width, height) : Math.min(width, height);
        int sample = 1;
        while (!ninePatch && bounds.outWidth / (sample * 2) >= coverWidth
                && bounds.outHeight / (sample * 2) >= coverHeight) {
            sample *= 2;
        }
        while (4L * (bounds.outWidth / sample) * (bounds.outHeight / sample) > maxBytes) {
            if (ninePatch || sample >= 1 << 10) return null;
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        try {
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (OutOfMemoryError | RuntimeException failed) {
            // The size was checked above, so this is a decoder failing on a malformed image.
            return null;
        }
    }

    /** Hands a result to the main thread. */
    @AnyThread
    private static void onMain(Runnable work) {
        new Handler(Looper.getMainLooper()).post(work);
    }

    private static SharedPreferences conversations(Context context) {
        return context.getSharedPreferences("conversation_messaging_themes", Context.MODE_PRIVATE);
    }

    /** Records a conversation's choice: a theme's id, {@link #NO_THEME}, or "" for the app-wide one. */
    @AnyThread
    public static void chooseConversation(Context context, long thread, String id) {
        SharedPreferences.Editor editor = conversations(context).edit();
        if (id.isEmpty()) editor.remove(Long.toString(thread));
        else editor.putString(Long.toString(thread), id);
        editor.apply();
    }

    /** A conversation's choice, as {@link #chooseConversation} recorded it, or null for none. */
    @AnyThread
    @Nullable
    public static String conversationChoice(Context context, long thread) {
        return conversations(context).getString(Long.toString(thread), null);
    }

    /** The theme's colour for a role, or the app's own for a role the theme lacks or misspells. */
    @AnyThread
    @ColorInt
    public int color(String role) {
        Integer color = colors.get(role);
        return color != null ? color : fallback(role);
    }

    /**
     * The colour for a role the theme hasn't one for: for text on one of the theme's surfaces,
     * black or white, whichever reads on it; otherwise the app's colour for the role.
     */
    @ColorInt
    private int fallback(String role) {
        switch (role) {
            case "onPrimary": return onColor(color("primary"));
            case "onAccent": return onColor(color("accent"));
            case "onIncoming": return onColor(color("incoming"));
            case "onOutgoing": return onColor(color("outgoing"));
            default: return appColor(app, role);
        }
    }

    /** Black or white, whichever reads better on the colour. */
    @ColorInt
    private static int onColor(@ColorInt int surface) {
        int behind = ColorUtils.setAlphaComponent(surface, 255);
        return ColorUtils.calculateContrast(Color.BLACK, behind) >= ColorUtils.calculateContrast(Color.WHITE, behind)
                ? Color.BLACK : Color.WHITE;
    }

    /** The app's colour for a role: the matching colour of the theme the app runs in. */
    @AnyThread
    @VisibleForTesting
    @ColorInt
    static int appColor(Context context, String role) {
        int attribute;
        switch (role) {
            case "primary": attribute = android.R.attr.colorPrimary; break;
            case "statusBar": attribute = android.R.attr.statusBarColor; break;
            case "accent": attribute = android.R.attr.colorAccent; break;
            case "background":
            case "chatBackground":
            case "surface":
            case "composer":
            case "incoming":
            case "outgoing": attribute = android.R.attr.colorBackground; break;
            case "secondaryText":
            case "divider": attribute = android.R.attr.textColorSecondary; break;
            default: attribute = android.R.attr.textColorPrimary;
        }
        Context themed = new ContextThemeWrapper(context, context.getApplicationInfo().theme);
        TypedValue value = new TypedValue();
        if (!themed.getTheme().resolveAttribute(attribute, value, true)) return FALLBACK_COLOR;
        if (value.resourceId != 0) {
            try {
                ColorStateList colors = ContextCompat.getColorStateList(themed, value.resourceId);
                return colors == null ? FALLBACK_COLOR : colors.getDefaultColor();
            } catch (Resources.NotFoundException notAColour) {
                return FALLBACK_COLOR;
            }
        }
        boolean colour = value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT;
        return colour ? value.data : FALLBACK_COLOR;
    }

    /** True if the theme has artwork for the role, whether or not it could be loaded. */
    @AnyThread
    public boolean hasImage(String role) {
        return artwork.containsKey(role);
    }

    /** The theme's image for a role, or null if it has none or it couldn't be loaded. */
    @MainThread
    @Nullable
    public Drawable image(Context context, String role) {
        Bitmap bitmap = images.get(role);
        if (bitmap == null) return null;
        Resources resources = context.getResources();
        byte[] chunk = bitmap.getNinePatchChunk();
        if (chunk != null && NinePatch.isNinePatchChunk(chunk)) {
            return new NinePatchDrawable(resources, bitmap, chunk, null, artwork.get(role));
        }
        return new BitmapDrawable(resources, bitmap);
    }

    /** The theme's cover if it was decoded before, without reading it. */
    @MainThread
    @Nullable
    public Bitmap cachedCover() {
        return COVERS.get(cover);
    }

    /** Decodes the theme's cover to about the given size and hands it, or null, to the main thread. */
    @AnyThread
    public void loadCover(Context context, int width, int height, Consumer<Bitmap> then) {
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            Bitmap bitmap = COVERS.get(cover);
            if (bitmap == null) {
                bitmap = decode(app, cover, width, height, MAX_COVER_BYTES);
                if (bitmap != null) COVERS.put(cover, bitmap);
            }
            Bitmap decoded = bitmap;
            onMain(() -> then.accept(decoded));
        });
    }

    /** The message bubble's art for a direction, or a rounded fill of its colour. */
    @MainThread
    public Drawable bubble(Context context, boolean outgoing) {
        String role = outgoing ? "outgoing" : "incoming";
        Drawable original = image(context, role);
        if (original instanceof NinePatchDrawable) return original;
        return rounded(context, color(role), 17);
    }

    public static GradientDrawable rounded(Context context, int color, float dp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp * context.getResources().getDisplayMetrics().density);
        return drawable;
    }

    /** Lets the worker finish, then forgets everything read from the manager, as a new process would. */
    @VisibleForTesting
    static void reset() throws InterruptedException, ExecutionException {
        WORKER.submit(() -> {}).get();
        synchronized (LOCK) {
            revision = null;
            catalog = Collections.emptyList();
            appWide = null;
            loaded = null;
        }
        COVERS.evictAll();
    }
}
