package com.xlythe.sms.adapter;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.xlythe.sms.R;

/**
 * The gallery panel's photos and videos, newest first. Each shows whether it's picked for the next
 * message: an empty ring, or its place among the picks, in a filled badge, with the item shrunk.
 */
public class AttachmentAdapter extends RecyclerView.Adapter<AttachmentAdapter.ViewHolder> {
    // How far a picked item shrinks, so the badge and the gap around it show it's picked.
    private static final float PICKED_SCALE = 0.85f;

    // How long a pick takes to show, in milliseconds.
    private static final long PICK_MILLIS = 150;

    private final AttachmentAdapter.OnItemClickListener mClickListener;
    private final Context mContext;
    private final Cursor mCursor;

    public AttachmentAdapter(Context context, Cursor cursor, AttachmentAdapter.OnItemClickListener listener) {
        mContext = context;
        mCursor = cursor;
        mClickListener = listener;
    }

    public static boolean isVideo(Cursor cursor) {
        return cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE))
                == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO;
    }

    public static Uri getMediaUri(Cursor cursor) {
        long id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID));
        return ContentUris.withAppendedId(isVideo(cursor) ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder implements View.OnClickListener {
        private final OnItemClickListener mListener;
        private final ImageView mImage;
        private final TextView mPick;
        private final Context mContext;
        // The item shown, to animate a pick only when it changes on the same item
        private Uri mUri;
        // The item's place among the picks when last shown, or 0 if it wasn't picked
        private int mOrder;

        public ViewHolder(View view, OnItemClickListener listener, Context context) {
            super(view);
            mContext = context;
            mListener = listener;
            mImage = view.findViewById(R.id.image);
            mPick = view.findViewById(R.id.pick);
            view.setOnClickListener(this);
        }

        /** Shows the item, and whether it's picked: {@code order} is its place, from 1, or 0. */
        public void bind(Uri uri, boolean video, int order) {
            boolean sameItem = uri.equals(mUri);
            if (!sameItem) {
                Glide.with(mContext)
                        .load(uri)
                        // The keyboard handoff draws a snapshot of this picker.
                        .disallowHardwareConfig()
                        .into(mImage);
            }
            mUri = uri;
            boolean picked = order > 0;
            mPick.setText(picked ? String.valueOf(order) : null);
            mPick.setBackgroundResource(picked ? R.drawable.gallery_pick_badge : R.drawable.gallery_pick_ring);
            float scale = picked ? PICKED_SCALE : 1f;
            if (sameItem && (order > 0) != (mOrder > 0)) {
                mImage.animate().scaleX(scale).scaleY(scale).setDuration(PICK_MILLIS).start();
            } else {
                mImage.animate().cancel();
                mImage.setScaleX(scale);
                mImage.setScaleY(scale);
            }
            mOrder = order;
            itemView.setContentDescription(mContext.getString(video ? R.string.gallery_video : R.string.gallery_photo));
            ViewCompat.setStateDescription(itemView,
                    picked ? mContext.getString(R.string.gallery_picked, order) : null);
        }

        @Override
        public void onClick(View v) {
            int position = getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION) {
                mListener.onItemClick(position);
            }
        }
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View layout = LayoutInflater.from(mContext).inflate(R.layout.attach_icon, parent, false);
        return new ViewHolder(layout, mClickListener, mContext);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, final int position) {
        mCursor.moveToPosition(position);
        Uri uri = getMediaUri(mCursor);
        holder.bind(uri, isVideo(mCursor), mClickListener.pickOrder(uri));
    }

    @Override
    public int getItemCount() {
        return mCursor.getCount();
    }

    public interface OnItemClickListener {
        /** The item at this position was tapped. */
        void onItemClick(int position);

        /** The item's place among the picks for the next message, from 1, or 0 if it isn't picked. */
        int pickOrder(@NonNull Uri uri);
    }
}
