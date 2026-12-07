package com.xlythe.sms.drawable;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.TypedValue;

import androidx.annotation.NonNull;

import com.xlythe.textmanager.text.Contact;

import java.util.Set;

/**
 * Draws a conversation's avatar as the bitmap of an adaptive icon, for its shortcut and share target.
 * Launchers, bubbles and the share sheet mask an adaptive icon to their own shape. Any other bitmap
 * they treat as a legacy icon, shrunk onto a white plate.
 */
public final class AdaptiveProfileIcon {
    /** An adaptive icon's full width. The edges beyond the visible middle are masked away. */
    private static final int ICON_SIZE_DP = 108;

    /** The middle of an adaptive icon that every mask leaves visible. */
    private static final int VISIBLE_SIZE_DP = 72;

    /**
     * A group's avatars at this width stay inside the 66dp circle every mask keeps whole, including
     * the round avatars a four-person group puts in the corners.
     */
    private static final int GROUP_SIZE_DP = 54;

    /** Behind a group's avatars: the grey avatars fall back to, dark enough not to read as a plate. */
    private static final int GROUP_BACKGROUND = 0xff757575;

    private AdaptiveProfileIcon() {}

    /**
     * Returns a full-bleed square for {@code IconCompat.createWithAdaptiveBitmap}. One person's colour
     * reaches the edges, with their initial or photo in the visible middle. A group's avatars sit
     * together on a grey square.
     */
    @NonNull
    public static Bitmap create(Context context, Set<Contact> contacts) {
        int size = Math.round(dp(context, ICON_SIZE_DP));
        Bitmap icon = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(icon);

        ProfileDrawable avatar;
        if (contacts.size() == 1) {
            avatar = new ProfileDrawable(context, contacts, dp(context, VISIBLE_SIZE_DP)) {
                @Override
                protected Bitmap clip(Bitmap photo) {
                    // The mask gives a photo its shape, so it fills the whole visible square.
                    return photo;
                }
            };
            // Filling the icon with the avatar's own colour makes the round avatar's edge disappear.
            canvas.drawColor(avatar.getBackgroundColor(contacts.iterator().next()));
        } else {
            avatar = new ProfileDrawable(context, contacts, dp(context, GROUP_SIZE_DP));
            canvas.drawColor(GROUP_BACKGROUND);
        }

        float inset = (size - avatar.getIntrinsicWidth()) / 2f;
        canvas.translate(inset, inset);
        avatar.draw(canvas);
        return icon;
    }

    private static float dp(Context context, int dp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, context.getResources().getDisplayMetrics());
    }
}
