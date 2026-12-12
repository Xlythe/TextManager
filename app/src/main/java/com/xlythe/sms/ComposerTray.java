package com.xlythe.sms;

import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The photos and videos waiting in a conversation's composer to go with the next message, shown as
 * thumbnails above the field, each with a button that takes it out again. A pasted photo is a copy
 * in the cache, a file uri; one taken out or left unsent has its copy deleted, and a sent one's copy
 * is kept, because the send reads it later. One picked from the gallery panel is the gallery's own,
 * a content uri, and is never deleted.
 */
@MainThread
public final class ComposerTray {
    /** Hears when photos come or go. */
    public interface Listener {
        /** Called after a photo is added or taken out, or the tray is emptied. */
        @MainThread
        void onTrayChanged();
    }

    /** The scroller around the thumbnails, shown only while the tray holds a photo. */
    private final View mScroller;
    /** The row of thumbnails, in the order the photos came. */
    private final ViewGroup mRow;
    /** Hears when photos come or go. */
    private final Listener mListener;
    /** The photos and videos, oldest first. */
    private final List<Uri> mPhotos = new ArrayList<>();

    public ComposerTray(@NonNull View scroller, @NonNull ViewGroup row, @NonNull Listener listener) {
        mScroller = scroller;
        mRow = row;
        mListener = listener;
    }

    /** Picks a media item, or unpicks it if it's already waiting in the tray. */
    public void toggle(@NonNull Uri photo) {
        if (mPhotos.contains(photo)) {
            remove(photo);
        } else {
            add(photo);
        }
    }

    /** Adds a photo or video at the end of the tray, unless it's there already. */
    public void add(@NonNull Uri photo) {
        if (mPhotos.contains(photo)) {
            return;
        }
        mPhotos.add(photo);
        View item = LayoutInflater.from(mRow.getContext())
                .inflate(R.layout.list_item_composer_photo, mRow, /* attachToRoot= */ false);
        Glide.with(item).load(photo).into((ImageView) item.findViewById(R.id.photo));
        item.findViewById(R.id.remove).setOnClickListener(v -> remove(photo));
        mRow.addView(item);
        mScroller.setVisibility(View.VISIBLE);
        // A new photo comes into view at the end of the row.
        mScroller.post(() -> mScroller.scrollTo(mRow.getWidth(), 0));
        mListener.onTrayChanged();
    }

    /** The photos waiting, oldest first. */
    @NonNull
    public List<Uri> getPhotos() {
        return Collections.unmodifiableList(new ArrayList<>(mPhotos));
    }

    /** Where a photo or video is in the tray, counting from 1, or 0 if it isn't there. */
    public int orderOf(@NonNull Uri photo) {
        return mPhotos.indexOf(photo) + 1;
    }

    /** True if no photo is waiting. */
    public boolean isEmpty() {
        return mPhotos.isEmpty();
    }

    /** Empties the tray once its photos have been sent, keeping their copies for the send. */
    public void clearSent() {
        clear();
    }

    /** Empties the tray of photos that won't be sent, deleting their copies. */
    public void discard() {
        for (Uri photo : mPhotos) {
            delete(photo);
        }
        clear();
    }

    /** The photos to restore after the screen is recreated. */
    @NonNull
    public ArrayList<Uri> save() {
        return new ArrayList<>(mPhotos);
    }

    /** Puts back the photos a recreated screen saved, if pasted ones' copies are still there. */
    public void restore(@NonNull List<Uri> photos) {
        for (Uri photo : photos) {
            if (!isCopy(photo) || (photo.getPath() != null && new File(photo.getPath()).exists())) {
                add(photo);
            }
        }
    }

    /** Takes a photo or video out of the tray, deleting it if it's a pasted copy. */
    public void remove(@NonNull Uri photo) {
        int index = mPhotos.indexOf(photo);
        if (index < 0) {
            return;
        }
        mPhotos.remove(index);
        delete(photo);
        mRow.removeViewAt(index);
        if (mPhotos.isEmpty()) {
            mScroller.setVisibility(View.GONE);
        }
        mListener.onTrayChanged();
    }

    private void clear() {
        mPhotos.clear();
        mRow.removeAllViews();
        mScroller.setVisibility(View.GONE);
        mListener.onTrayChanged();
    }

    /** True for a pasted photo's copy in the cache, which the tray owns; false for the gallery's. */
    private static boolean isCopy(Uri photo) {
        return "file".equals(photo.getScheme());
    }

    private static void delete(Uri photo) {
        if (isCopy(photo) && photo.getPath() != null) {
            // A copy that's already gone needs nothing more.
            new File(photo.getPath()).delete();
        }
    }
}
