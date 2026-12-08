package com.xlythe.sms.drawable;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.util.TypedValue;

import androidx.annotation.NonNull;

import com.xlythe.sms.util.ContactColors;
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

    /** Behind a group's avatars, which have no one colour to fill the icon with. */
    private static final int GROUP_BACKGROUND = Color.WHITE;

    private AdaptiveProfileIcon() {}

    /**
     * Returns a full-bleed square for {@code IconCompat.createWithAdaptiveBitmap}. One person's photo,
     * or their colour with their initial in the visible middle, reaches the edges. A group's avatars
     * sit together on a white square.
     */
    @NonNull
    public static Bitmap create(Context context, Set<Contact> contacts) {
        int size = Math.round(dp(context, ICON_SIZE_DP));
        Bitmap icon = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(icon);

        ProfileDrawable avatar;
        if (contacts.size() == 1) {
            Contact person = contacts.iterator().next();
            // A photo fills the whole icon. An initial stays in the visible middle.
            float avatarSize = person.getPhotoUri() != null ? size : dp(context, VISIBLE_SIZE_DP);
            avatar = new ProfileDrawable(context, contacts, avatarSize) {
                @Override
                protected Bitmap clip(Bitmap photo) {
                    // The mask gives a photo its shape.
                    return photo;
                }
            };
            // Filling the icon with the avatar's own colour makes the round avatar's edge disappear.
            canvas.drawColor(ContactColors.get(context, person.getNumber()));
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
