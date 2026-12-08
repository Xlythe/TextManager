package com.xlythe.sms.util;

import android.content.Context;
import android.text.Html;
import android.text.Spanned;

import androidx.annotation.AnyThread;
import androidx.annotation.ColorInt;
import androidx.core.content.ContextCompat;

import com.xlythe.sms.R;

public class ColorUtils {
    /** The three conversation colours the dark theme draws a shade lighter; see {@link #inTheme}. */
    private static final int PURPLE = 0xff9c27b0;
    private static final int DEEP_PURPLE = 0xff673ab7;
    private static final int INDIGO = 0xff3f51b5;

    /**
     * The conversation's colour as the current theme draws it, for its received messages, its avatar
     * and its Send button.
     */
    @AnyThread
    @ColorInt
    public static int getColor(Context context, long threadId) {
        return inTheme(context, getColor(threadId));
    }

    /**
     * A conversation colour as the current theme draws it. On the dark theme's surfaces purple, deep
     * purple and indigo fall under 3:1, so it draws them a shade lighter (values-night); every other
     * colour, and all of them in the light theme, are drawn as they are.
     */
    @AnyThread
    @ColorInt
    public static int inTheme(Context context, @ColorInt int color) {
        switch (color) {
            case PURPLE:
                return ContextCompat.getColor(context, R.color.conversation_purple);
            case DEEP_PURPLE:
                return ContextCompat.getColor(context, R.color.conversation_deep_purple);
            case INDIGO:
                return ContextCompat.getColor(context, R.color.conversation_indigo);
            default:
                return color;
        }
    }

    public static int getColor(long threadId) {
        int num = (int) (threadId % 13);
        switch (num) {
            case 0:
                return 0xffdb4437;
            case 1:
                return 0xffe91e63;
            case 2:
                return PURPLE;
            case 3:
                return DEEP_PURPLE;
            case 4:
                return INDIGO;
            case 5:
                return 0xff039be5;
            case 6:
                return 0xff4285f4;
            case 7:
                return 0xff0097a7;
            case 8:
                return 0xff009688;
            case 9:
                return 0xff0f9d58;
            case 10:
                return 0xff689f38;
            case 11:
                return 0xffef6c00;
            case 12:
                return 0xffff5722;
            default:
                return 0xff757575;
        }
    }

    public static int getDarkColor(long threadId) {
        int num = (int) (threadId % 13);
        switch (num) {
            case 0:
                return 0xffaf362c;
            case 1:
                return 0xffc2185b;
            case 2:
                return 0xff7c1f8c;
            case 3:
                return 0xff512da8;
            case 4:
                return 0xff303f9f;
            case 5:
                return 0xff0277bd;
            case 6:
                return 0xff346ac3;
            case 7:
                return 0xff00838f;
            case 8:
                return 0xff00796b;
            case 9:
                return 0xff0c7d46;
            case 10:
                return 0xff558b2f;
            case 11:
                return 0xffe65100;
            case 12:
                return 0xffe64a19;
            default:
                return 0xff424242;
        }
    }

    public static Spanned color(int color, String text) {
        return Html.fromHtml("<font color='#" + Integer.toHexString(color) + "'>" + text + " </font>");
    }
}
