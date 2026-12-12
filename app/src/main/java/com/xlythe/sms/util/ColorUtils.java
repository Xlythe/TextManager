package com.xlythe.sms.util;

import android.content.Context;
import android.graphics.Color;
import android.text.Html;
import android.text.Spanned;

import androidx.annotation.AnyThread;
import androidx.annotation.ColorInt;

public class ColorUtils {
    private static final String PREFS = "conversation_colors";
    private static final String[] NAMES = {"Red", "Pink", "Purple", "Deep purple", "Indigo",
            "Light blue", "Blue", "Cyan", "Teal", "Green", "Light green", "Orange", "Deep orange"};

    public static String[] names() { return NAMES.clone(); }

    public static int[] presets() {
        int[] colors = new int[NAMES.length];
        for (int i = 0; i < colors.length; i++) colors[i] = getColor(i);
        return colors;
    }

    public static int preset(Context context, long threadId) {
        int selected = selectedPreset(context, threadId);
        return selected >= 0 ? selected : (int) Math.floorMod(threadId, NAMES.length);
    }

    /** Returns the saved choice, or -1 when the conversation uses the default. */
    public static int selectedPreset(Context context, long threadId) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(Long.toString(threadId), -1);
    }

    public static void setPreset(Context context, long threadId, int index) {
        if (index < 0 || index >= NAMES.length) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(Long.toString(threadId), index).apply();
    }

    /** Forgets a conversation's colour, so it goes back to the one its thread id gives it. */
    @AnyThread
    public static void clearPreset(Context context, long threadId) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(Long.toString(threadId)).apply();
    }

    public static int getColor(Context context, long threadId) {
        return getColor(preset(context, threadId));
    }

    /** Shared fill for a conversation's avatar, outgoing messages and composer actions. */
    @ColorInt
    public static int conversationFill(Context context, long threadId) {
        return behindWhite(getColor(context, threadId));
    }

    public static int getDarkColor(Context context, long threadId) {
        return getDarkColor(preset(context, threadId));
    }

    @ColorInt
    public static int readableInk(@ColorInt int background) {
        return androidx.core.graphics.ColorUtils.calculateLuminance(background) >= 0.179
                ? Color.BLACK : Color.WHITE;
    }

    /** Shades a conversation fill only far enough for its white foreground to read at 4.5:1. */
    @ColorInt
    public static int behindWhite(@ColorInt int color) {
        if (androidx.core.graphics.ColorUtils.calculateContrast(Color.WHITE, color) >= 4.5) return color;
        float tooLight = 0f;
        float readable = 1f;
        while (readable - tooLight > 1f / 256f) {
            float shade = (tooLight + readable) / 2f;
            int fill = androidx.core.graphics.ColorUtils.blendARGB(color, Color.BLACK, shade);
            if (androidx.core.graphics.ColorUtils.calculateContrast(Color.WHITE, fill) >= 4.5) {
                readable = shade;
            } else {
                tooLight = shade;
            }
        }
        return androidx.core.graphics.ColorUtils.blendARGB(color, Color.BLACK, readable);
    }
    /**
     * The conversation's accent colour. Each preset is
     * a Material colour moved to the brand teal's tone (#009688, HCT tone 55.7), keeping its hue and
     * as much chroma as that tone allows, so every conversation looks as light as the teal. The
     * tone also keeps each one 3:1 or more against the light and dark surfaces alike.
     */
    @AnyThread
    @ColorInt
    public static int getColor(long threadId) {
        int num = (int) (threadId % 13);
        switch (num) {
            case 0:
                return 0xffeb4f41; // Red
            case 1:
                return 0xfffa2f6f; // Pink
            case 2:
                return 0xffc854da; // Purple
            case 3:
                return 0xff986deb; // Deep purple
            case 4:
                return 0xff6c7ee4; // Indigo
            case 5:
                return 0xff008dd1; // Light blue
            case 6:
                return 0xff3f83f2; // Blue
            case 7:
                return 0xff0093a3; // Cyan
            case 8:
                return 0xff009688; // Teal, the brand's own
            case 9:
                return 0xff039955; // Green
            case 10:
                return 0xff5d942e; // Light green
            case 11:
                return 0xffda6200; // Orange
            case 12:
                return 0xffef4c16; // Deep orange
            default:
                return 0xff858585; // Grey
        }
    }

    /**
     * The conversation's status bar colour: its darker Material shade moved to the tone of the brand's
     * status bar (#00897B, HCT tone 51.1) in the same way, so it sits above the conversation as the
     * brand's sits above the inbox.
     */
    @AnyThread
    @ColorInt
    public static int getDarkColor(long threadId) {
        int num = (int) (threadId % 13);
        switch (num) {
            case 0:
                return 0xffd04e42; // Red
            case 1:
                return 0xffdf3470; // Pink
            case 2:
                return 0xffb153bf; // Purple
            case 3:
                return 0xff8464de; // Deep purple
            case 4:
                return 0xff6372d3; // Indigo
            case 5:
                return 0xff1a7fc5; // Light blue
            case 6:
                return 0xff4478d2; // Blue
            case 7:
                return 0xff0c8692; // Cyan
            case 8:
                return 0xff00897b; // Teal, the brand's status bar
            case 9:
                return 0xff248b52; // Green
            case 10:
                return 0xff51872c; // Light green
            case 11:
                return 0xffd64b00; // Orange
            case 12:
                return 0xffdc4311; // Deep orange
            default:
                return 0xff7a7a7a; // Grey
        }
    }

    public static Spanned color(int color, String text) {
        return Html.fromHtml("<font color='#" + Integer.toHexString(color) + "'>" + text + " </font>");
    }
}
