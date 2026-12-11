package com.xlythe.sms.view;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.UiThread;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.makeramen.roundedimageview.RoundedImageView;
import com.xlythe.sms.R;
import com.xlythe.textmanager.text.Attachment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * The photos and videos of a message that carries several, as one block in a lone photo's place:
 * two side by side, three as one large beside two stacked, and four or more two by two, with the
 * number left over on the last. Tapping that number shows the rest, two to a row.
 */
@UiThread
public class PhotoGridView extends ViewGroup {
    /** Told when a part's tile is tapped. */
    public interface Listener {
        void onPartClicked(@NonNull Attachment part);
    }

    /** How many tiles show until the number left over is tapped. */
    private static final int COLLAPSED_TILES = 4;

    /** Over the last tile while it carries the number left over: black at 50%. */
    @ColorInt
    private static final int MORE_SCRIM = 0x80000000;

    /** A tile's side in a row of two, a lone photo's side when there's room for two. */
    private final int mTileSize;
    /** The space between tiles. */
    private final int mGap;
    /** The rounding of the block's outer corners, a lone photo's rounding. */
    private final float mRadius;

    /** The photos and videos shown, in the message's order. */
    private final List<Attachment> mParts = new ArrayList<>();
    /** Where each shown tile sits, worked out in onMeasure. */
    private final List<Rect> mFrames = new ArrayList<>();
    /** Identifies the message the parts came from, so binding it again keeps the rest shown. */
    @Nullable
    private Object mKey;
    /** Whether every part shows, after the number left over was tapped. */
    private boolean mExpanded;
    /** The colour laid over every tile while the message is selected, or transparent. */
    @ColorInt
    private int mTint = Color.TRANSPARENT;
    /** Told when a tile is tapped. */
    @Nullable
    private Listener mListener;
    /** Told when a tile is long-pressed, as the bubble is. */
    @Nullable
    private OnLongClickListener mLongClickListener;

    public PhotoGridView(Context context) {
        this(context, null);
    }

    public PhotoGridView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        mTileSize = getResources().getDimensionPixelSize(R.dimen.message_attachment_dimen);
        mGap = getResources().getDimensionPixelSize(R.dimen.message_photo_grid_gap);
        mRadius = getResources().getDimension(R.dimen.message_attachment_radius);
    }

    /** The photos and videos among a message's parts, in order. */
    @NonNull
    public static List<Attachment> photosAndVideos(@NonNull List<Attachment> parts) {
        List<Attachment> visual = new ArrayList<>();
        for (Attachment part : parts) {
            switch (part.getType()) {
                case IMAGE:
                case HIGH_RES_IMAGE:
                case VIDEO:
                    visual.add(part);
                    break;
                default:
                    break;
            }
        }
        return visual;
    }

    public void setListener(@Nullable Listener listener) {
        mListener = listener;
    }

    public void setOnTileLongClickListener(@Nullable OnLongClickListener listener) {
        mLongClickListener = listener;
    }

    /**
     * Shows these parts of the message {@code key} names. Binding the same message again keeps
     * the rest shown if they were.
     */
    public void setParts(@Nullable Object key, @NonNull List<Attachment> parts) {
        if (!Objects.equals(mKey, key)) {
            mExpanded = false;
        }
        mKey = key;
        mParts.clear();
        mParts.addAll(parts);
        bindTiles();
    }

    /** Lays a colour over every tile, or clears it with transparent. */
    public void setTint(@ColorInt int color) {
        mTint = color;
        for (int i = 0; i < getChildCount(); i++) {
            tintTile((Tile) getChildAt(i));
        }
    }

    /** The parts shown, in order. */
    @NonNull
    public List<Attachment> getParts() {
        return Collections.unmodifiableList(mParts);
    }

    private int shownCount() {
        return mExpanded ? mParts.size() : Math.min(mParts.size(), COLLAPSED_TILES);
    }

    /** How many parts the last tile stands in for beyond itself, or 0 when every part shows. */
    private int leftOver() {
        return mParts.size() - shownCount();
    }

    private void bindTiles() {
        int shown = shownCount();
        while (getChildCount() > shown) {
            Tile tile = (Tile) getChildAt(getChildCount() - 1);
            Glide.with(getContext()).clear(tile.mPhoto);
            removeViewAt(getChildCount() - 1);
        }
        while (getChildCount() < shown) {
            addView(new Tile(getContext()));
        }
        for (int i = 0; i < shown; i++) {
            bindTile((Tile) getChildAt(i), mParts.get(i), i == shown - 1 ? leftOver() : 0);
        }
        requestLayout();
    }

    private void bindTile(Tile tile, Attachment part, int leftOver) {
        boolean video = part.getType() == Attachment.Type.VIDEO;
        tile.mVideoLabel.setVisibility(video && leftOver == 0 ? VISIBLE : GONE);
        tile.mMore.setVisibility(leftOver > 0 ? VISIBLE : GONE);
        tile.mMore.setText(getResources().getString(R.string.photo_grid_left_over, leftOver));
        tile.mMoreShown = leftOver > 0;
        tile.setContentDescription(leftOver > 0
                ? getResources().getQuantityString(R.plurals.photo_grid_show_more, leftOver, leftOver)
                : getResources().getString(video ? R.string.photo_grid_video : R.string.photo_grid_photo));
        tintTile(tile);

        tile.setOnClickListener(v -> {
            if (leftOver > 0) {
                mExpanded = true;
                bindTiles();
            } else if (mListener != null) {
                mListener.onPartClicked(part);
            }
        });
        tile.setOnLongClickListener(v -> mLongClickListener != null && mLongClickListener.onLongClick(this));

        if (Objects.equals(tile.mUri, part.getUri())) {
            return;
        }
        tile.mUri = part.getUri();
        tile.mBroken.setVisibility(GONE);
        Glide.with(getContext())
                .load(part.getUri())
                // A newly sent bubble can be drawn into a software bitmap for its animation.
                .disallowHardwareConfig()
                .centerCrop()
                // As drawables rather than a background, so the tile's rounding applies to them.
                .placeholder(new ColorDrawable(ContextCompat.getColor(getContext(), R.color.loading)))
                .error(new ColorDrawable(ContextCompat.getColor(getContext(), R.color.loading)))
                .listener(new RequestListener<Drawable>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e, @Nullable Object model,
                            @NonNull Target<Drawable> target, boolean isFirstResource) {
                        tile.mBroken.setVisibility(VISIBLE);
                        return false;
                    }

                    @Override
                    public boolean onResourceReady(@NonNull Drawable resource, @NonNull Object model,
                            Target<Drawable> target, @NonNull DataSource dataSource,
                            boolean isFirstResource) {
                        tile.mBroken.setVisibility(GONE);
                        return false;
                    }
                })
                .into(tile.mPhoto);
    }

    private void tintTile(Tile tile) {
        int color = tile.mMoreShown
                ? (mTint == Color.TRANSPARENT ? MORE_SCRIM : ColorUtils.compositeColors(mTint, MORE_SCRIM))
                : mTint;
        if (color == Color.TRANSPARENT) {
            tile.mPhoto.clearColorFilter();
        } else {
            tile.mPhoto.setColorFilter(color, PorterDuff.Mode.SRC_ATOP);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = 2 * mTileSize + mGap;
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            width = Math.min(width, MeasureSpec.getSize(widthMeasureSpec));
        }
        int height = layoutFrames(width, shownCount());
        for (int i = 0; i < getChildCount(); i++) {
            Rect frame = mFrames.get(i);
            getChildAt(i).measure(
                    MeasureSpec.makeMeasureSpec(frame.width(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(frame.height(), MeasureSpec.EXACTLY));
            roundOuterCorners((Tile) getChildAt(i), frame, width, height);
        }
        setMeasuredDimension(width, height);
    }

    /** Works out where each of {@code count} tiles sits in this width, and returns the height. */
    private int layoutFrames(int width, int count) {
        mFrames.clear();
        if (count == 3) {
            // One large square beside two small ones stacked, the large as tall as the two.
            int small = (width - 2 * mGap) / 3;
            int large = width - mGap - small;
            mFrames.add(new Rect(0, 0, large, large));
            mFrames.add(new Rect(large + mGap, 0, width, small));
            mFrames.add(new Rect(large + mGap, large - small, width, large));
            return large;
        }
        // Squares two to a row; an odd last one takes its row alone.
        int side = (width - mGap) / 2;
        int top = 0;
        for (int i = 0; i < count; i += 2) {
            if (i + 1 < count) {
                mFrames.add(new Rect(0, top, side, top + side));
                mFrames.add(new Rect(width - side, top, width, top + side));
            } else {
                mFrames.add(new Rect(0, top, width, top + side));
            }
            top += side + mGap;
        }
        return Math.max(0, top - mGap);
    }

    /** Rounds a tile's corners where they're the block's corners, as a lone photo's are. */
    private void roundOuterCorners(Tile tile, Rect frame, int width, int height) {
        tile.mPhoto.setCornerRadius(
                frame.left == 0 && frame.top == 0 ? mRadius : 0,
                frame.right == width && frame.top == 0 ? mRadius : 0,
                frame.left == 0 && frame.bottom == height ? mRadius : 0,
                frame.right == width && frame.bottom == height ? mRadius : 0);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount() && i < mFrames.size(); i++) {
            Rect frame = mFrames.get(i);
            getChildAt(i).layout(frame.left, frame.top, frame.right, frame.bottom);
        }
    }

    /** One part: the picture, a mark for a video or one that won't load, and the number left over. */
    private static final class Tile extends FrameLayout {
        /** The part's picture, cropped to the tile. */
        private final RoundedImageView mPhoto;
        /** Marks a video, as on a lone video. */
        private final ImageView mVideoLabel;
        /** Marks a part that won't load, in the tile's place. */
        private final ImageView mBroken;
        /** How many parts are left over, on the last tile until they're shown. */
        private final TextView mMore;
        /** The picture loaded or loading, so binding the same part again doesn't reload it. */
        @Nullable
        private Uri mUri;
        /** Whether the tile carries the number left over, which darkens it. */
        private boolean mMoreShown;

        Tile(Context context) {
            super(context);
            setClickable(true);
            setFocusable(true);

            mPhoto = new RoundedImageView(context);
            mPhoto.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(mPhoto, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            mVideoLabel = new ImageView(context);
            mVideoLabel.setBackgroundResource(R.drawable.video);
            mVideoLabel.setVisibility(GONE);
            addView(mVideoLabel, new LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

            mBroken = new ImageView(context);
            mBroken.setImageResource(R.drawable.ic_broken_image);
            mBroken.setVisibility(GONE);
            addView(mBroken, new LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

            mMore = new TextView(context);
            mMore.setTextColor(Color.WHITE);
            mMore.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            mMore.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            mMore.setVisibility(GONE);
            mMore.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(mMore, new LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        }
    }
}
