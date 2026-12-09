package com.xlythe.messaging.theme;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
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
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MessagingTheme {
    public static final String MANAGER = "com.xlythe.stickers.manager";
    public static final Uri SELECTIONS = Uri.parse("content://" + MANAGER + ".messaging-themes");
    private static final String CATALOG = "messaging-themes/catalog.json";
    public static final String NO_THEME = "none";
    private static final LruCache<String, Bitmap> IMAGES = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getByteCount(); }
    };
    private static long revision;
    private static List<MessagingTheme> catalog = Collections.emptyList();

    public final String id;
    public final String title;
    public final String artist;
    private final JSONObject palette;
    private final JSONObject artwork;
    private final String cover;

    private MessagingTheme(JSONObject theme) throws JSONException {
        id = theme.getString("id");
        title = theme.getString("title");
        artist = theme.getString("artist");
        palette = theme.getJSONObject("colors");
        artwork = theme.optJSONObject("assets");
        cover = theme.getString("artwork");
    }

    private static long managerRevision(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(MANAGER, 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException missing) {
            return 0;
        }
    }

    public static synchronized List<MessagingTheme> installed(Context context) {
        long updated = managerRevision(context);
        if (updated == 0) {
            revision = 0;
            catalog = Collections.emptyList();
            IMAGES.evictAll();
            return catalog;
        }
        if (revision == updated) return catalog;
        List<MessagingTheme> themes = new ArrayList<>();
        try (InputStream input = openAsset(context, CATALOG)) {
            if (input == null) return Collections.emptyList();
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int size; (size = input.read(buffer)) != -1; ) {
                if (data.size() + size > 2_000_000) return Collections.emptyList();
                data.write(buffer, 0, size);
            }
            JSONArray entries = new JSONArray(data.toString("UTF-8"));
            for (int i = 0; i < entries.length(); i++) {
                themes.add(new MessagingTheme(entries.getJSONObject(i)));
            }
        } catch (IOException | JSONException | SecurityException missing) {
            return Collections.emptyList();
        }
        revision = updated;
        IMAGES.evictAll();
        catalog = Collections.unmodifiableList(themes);
        return catalog;
    }

    private static InputStream openAsset(Context context, String relative) throws IOException {
        if (!relative.startsWith("messaging-themes/") || !relative.matches("[a-zA-Z0-9_./-]+")
                || relative.contains("..")) return null;
        // The authority and host opt-in are provided by ThemeEngine's asset provider.
        Uri uri = new Uri.Builder().scheme("content").authority(MANAGER + ".FileProvider")
                .path("/" + relative).build();
        return context.getContentResolver().openInputStream(uri);
    }

    private static SharedPreferences conversations(Context context) {
        return context.getSharedPreferences("conversation_messaging_themes", Context.MODE_PRIVATE);
    }

    public static void chooseConversation(Context context, long thread, String id) {
        SharedPreferences.Editor editor = conversations(context).edit();
        if (id.isEmpty()) editor.remove(Long.toString(thread));
        else editor.putString(Long.toString(thread), id);
        editor.apply();
    }

    public static String conversationChoice(Context context, long thread) {
        return conversations(context).getString(Long.toString(thread), null);
    }

    public static MessagingTheme selected(Context context, long thread) {
        List<MessagingTheme> installed = installed(context);
        if (installed.isEmpty()) return null;
        String choice = thread < 0 ? null : conversationChoice(context, thread);
        if (NO_THEME.equals(choice)) return null;
        for (MessagingTheme theme : installed) if (theme.id.equals(choice)) return theme;
        try {
            Bundle result = context.getContentResolver().call(SELECTIONS, "selectedTheme", null, null);
            if (result != null) {
                String applied = result.getString("themeId");
                for (MessagingTheme theme : installed) if (theme.id.equals(applied)) return theme;
            }
        } catch (IllegalArgumentException | SecurityException removed) {
            // A manager update or uninstall can occur between discovery and the read.
        }
        return null;
    }

    public int color(String role) {
        return Color.parseColor(palette.optString(role, palette.optString("text", "#202020")));
    }

    public Drawable cover(Context context) { return drawable(context, cover); }

    /** True if the theme has artwork for the role, found without loading it. */
    public boolean hasImage(String role) {
        return artwork != null && !artwork.optString(role).isEmpty();
    }

    public Drawable image(Context context, String role) {
        return drawable(context, artwork == null ? "" : artwork.optString(role));
    }

    private Drawable drawable(Context context, String path) {
        if (path.isEmpty()) return null;
        Bitmap bitmap = IMAGES.get(path);
        if (bitmap == null) {
            try (InputStream input = openAsset(context, path)) {
                if (input == null) return null;
                bitmap = BitmapFactory.decodeStream(input);
            } catch (IOException | SecurityException ignored) {
                return null;
            }
            if (bitmap == null) return null;
            IMAGES.put(path, bitmap);
        }
        Resources resources = context.getResources();
        byte[] chunk = bitmap.getNinePatchChunk();
        if (chunk != null && NinePatch.isNinePatchChunk(chunk)) {
            return new NinePatchDrawable(resources, bitmap, chunk, null, path);
        }
        return new BitmapDrawable(resources, bitmap);
    }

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
}
