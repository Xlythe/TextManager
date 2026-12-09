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
 * The photos waiting in a conversation's composer to go with the next message, shown as thumbnails
 * above the field, each with a button that takes it out again. Every photo is a copy in the cache.
 * A photo that's taken out or left unsent has its copy deleted. A sent photo's copy is kept, because
 * the send reads it later.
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
    /** The photos, oldest first, as file uris of their copies. */
    private final List<Uri> mPhotos = new ArrayList<>();

    public ComposerTray(@NonNull View scroller, @NonNull ViewGroup row, @NonNull Listener listener) {
        mScroller = scroller;
        mRow = row;
        mListener = listener;
    }

    /** Adds a photo, a file uri of its copy in the cache, at the end of the tray. */
    public void add(@NonNull Uri photo) {
        mPhotos.add(photo);
        View item = LayoutInflater.from(mRow.getContext())
                .inflate(R.layout.list_item_composer_photo, mRow, /* attachToRoot= */ false);
        Glide.with(item).load(photo).into((ImageView) item.findViewById(R.id.photo));
        item.findViewById(R.id.remove).setOnClickListener(v -> remove(photo, item));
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

    /** Puts back the photos a recreated screen saved, if their copies are still there. */
    public void restore(@NonNull List<Uri> photos) {
        for (Uri photo : photos) {
            if (photo.getPath() != null && new File(photo.getPath()).exists()) {
                add(photo);
            }
        }
    }

    private void remove(Uri photo, View item) {
        if (!mPhotos.remove(photo)) {
            return;
        }
        delete(photo);
        mRow.removeView(item);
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

    private static void delete(Uri photo) {
        if (photo.getPath() != null) {
            // A copy that's already gone needs nothing more.
            new File(photo.getPath()).delete();
        }
    }
}
