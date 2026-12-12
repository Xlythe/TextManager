package com.xlythe.textmanager.text;

import android.content.Context;

/** An app-level preference for photo size within the carrier's MMS limits. */
public enum MmsPhotoQuality {
    AUTOMATIC,
    SMALLER;

    private static final String PREFERENCES = "mms_media";
    private static final String KEY = "photo_quality";

    public static MmsPhotoQuality selected(Context context) {
        String value = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(KEY, AUTOMATIC.name());
        return SMALLER.name().equals(value) ? SMALLER : AUTOMATIC;
    }

    public void select(Context context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putString(KEY, name()).apply();
    }
}
