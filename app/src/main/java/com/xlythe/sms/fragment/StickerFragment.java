package com.xlythe.sms.fragment;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.xlythe.sms.R;
import com.xlythe.sms.util.InteractionHaptics;
import com.xlythe.sms.StickerPanel;
import com.xlythe.sms.adapter.StickerAdapter;
import com.xlythe.sms.pojo.Sticker;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

public class StickerFragment extends Fragment implements StickerPanel.Listener {
    /**
     * The screen showing this tab. The sticker manager's pack row takes the place of the screen's
     * attachment row while the manager's panel shows; the built-in stickers leave the row alone.
     */
    public interface Host {
        /** Hides the attachment row for the panel's pack row, or shows it again. */
        @MainThread
        void setAttachmentRowHidden(boolean hidden);

        /** Closes this tab, as the panel's back arrow asks. */
        @MainThread
        void closeStickers();
    }

    private static final String TAG = StickerFragment.class.getSimpleName();
    private static final boolean DEBUG = false;

    // How long a sticker preview takes to grow in or fade out, in milliseconds.
    private static final long PREVIEW_MILLIS = 150;

    // How big a sticker preview starts, before it grows to its full size.
    private static final float PREVIEW_START_SCALE = 0.6f;

    public static final String ARG_MESSAGE = "message";

    public static StickerFragment newInstance(Text text) {
        StickerFragment fragment = new StickerFragment();
        Bundle args = new Bundle();
        args.putParcelable(ARG_MESSAGE, text);
        fragment.setArguments(args);
        return fragment;
    }

    /** The message being replied to; stickers go to its conversation. */
    private Text mText;

    /** Holds Sticker Pack Manager's picker, or the built-in stickers in its place. */
    @Nullable
    private FrameLayout mRoot;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        if (getArguments() != null) {
            mText = getArguments().getParcelable(ARG_MESSAGE);
        }

        mRoot = new FrameLayout(inflater.getContext());
        // Sticker Pack Manager's picker when it's installed and trusted, else the built-in stickers.
        View panel = StickerPanel.create(inflater.getContext(), this);
        mRoot.addView(panel != null ? panel : builtInStickers(inflater, mRoot));
        if (panel != null) setAttachmentRowHidden(true);
        return mRoot;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        setAttachmentRowHidden(false);
        mRoot = null;
    }

    @MainThread
    @Override
    public void onBack() {
        if (getActivity() instanceof Host) ((Host) getActivity()).closeStickers();
    }

    @MainThread
    private void setAttachmentRowHidden(boolean hidden) {
        if (getActivity() instanceof Host) ((Host) getActivity()).setAttachmentRowHidden(hidden);
    }

    @MainThread
    @Override
    public void onSticker(@NonNull Uri uri, @NonNull String mimeType) {
        Context context = getContext();
        if (context == null) return;
        // The same MMS image path as a built-in sticker: a GIF that fits stays animated.
        TextManager.getInstance(context).send(new ImageAttachment(uri, Attachment.Type.HIGH_RES_IMAGE)).to(mText);
        InteractionHaptics.confirm(mRoot);
    }

    @MainThread
    @Override
    public void onUnavailable() {
        if (mRoot == null) return;
        setAttachmentRowHidden(false);
        mRoot.removeAllViews();
        mRoot.addView(builtInStickers(LayoutInflater.from(mRoot.getContext()), mRoot));
    }

    /**
     * The stickers built into the app, for when no sticker panel is installed. A long-press shows the
     * sticker bigger over the grid until the finger lifts, or the preview is tapped.
     */
    private View builtInStickers(LayoutInflater inflater, ViewGroup container) {
        ViewGroup rootView = (ViewGroup) inflater.inflate(R.layout.fragment_sticker, container, false);
        RecyclerView gridView = rootView.findViewById(R.id.content);
        View preview = rootView.findViewById(R.id.sticker_preview);
        ImageView previewImage = rootView.findViewById(R.id.sticker_preview_image);
        preview.setOnClickListener(v -> hidePreview(preview));
        gridView.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            @Override
            public boolean onInterceptTouchEvent(@NonNull RecyclerView recyclerView, @NonNull MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    // The finger that long-pressed has lifted.
                    hidePreview(preview);
                }
                return false;
            }
        });
        gridView.setAdapter(new StickerAdapter(getContext(), new StickerAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Sticker sticker) {
                TextManager.getInstance(getContext()).send(new ImageAttachment(sticker.getUri(getContext()), Attachment.Type.HIGH_RES_IMAGE)).to(mText);
                InteractionHaptics.confirm(gridView);
            }

            @Override
            public void onItemLongClick(Sticker sticker) {
                previewImage.setImageResource(sticker.getThumbnail());
                showPreview(preview, previewImage);
            }
        }));
        gridView.setLayoutManager(new GridAutofitLayoutManager(getContext()));
        return rootView;
    }

    /** Grows the previewed sticker in over the grid. */
    private static void showPreview(View preview, View image) {
        preview.animate().cancel();
        preview.setAlpha(0f);
        preview.setVisibility(View.VISIBLE);
        preview.animate().alpha(1f).setDuration(PREVIEW_MILLIS).start();
        image.setScaleX(PREVIEW_START_SCALE);
        image.setScaleY(PREVIEW_START_SCALE);
        image.animate().scaleX(1f).scaleY(1f).setDuration(PREVIEW_MILLIS)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    /** Fades the preview out, if it's showing. */
    private static void hidePreview(View preview) {
        if (preview.getVisibility() != View.VISIBLE) {
            return;
        }
        preview.animate().cancel();
        preview.animate().alpha(0f).setDuration(PREVIEW_MILLIS)
                .withEndAction(() -> preview.setVisibility(View.GONE)).start();
    }

    private static class GridAutofitLayoutManager extends GridLayoutManager {
        private int mColumnWidth;
        private boolean mColumnWidthChanged = true;

        public GridAutofitLayoutManager(Context context) {
            // Initially set spanCount to 1, will be changed automatically later.
            super(context, 1);
        }

        private void setColumnWidth(int newColumnWidth) {
            log("setColumnWidth newColumnWidth=%s", newColumnWidth);
            if (newColumnWidth > 0 && newColumnWidth != mColumnWidth) {
                mColumnWidth = newColumnWidth;
                mColumnWidthChanged = true;
            }
        }

        private void measureChildren(RecyclerView.Recycler recycler) {
            if (getChildCount() == 0) {
                //Scrap measure one child
                View scrap = recycler.getViewForPosition(0);
                addView(scrap);
                measureChildWithMargins(scrap, 0, 0);

                /*
                 * We make some assumptions in this code based on every child
                 * view being the same size (i.e. a uniform grid). This allows
                 * us to compute the following values up front because they
                 * won't change.
                 */
                setColumnWidth(getDecoratedMeasuredWidth(scrap));

                detachAndScrapView(scrap, recycler);
            }

            if (mColumnWidthChanged && mColumnWidth > 0) {
                int totalSpace;
                if (getOrientation() == RecyclerView.VERTICAL) {
                    totalSpace = getWidth() - getPaddingRight() - getPaddingLeft();
                } else {
                    totalSpace = getHeight() - getPaddingTop() - getPaddingBottom();
                }
                int spanCount = Math.max(1, totalSpace / mColumnWidth);
                log("totalSpace=%s, spanCount=%s", totalSpace, spanCount);
                setSpanCount(spanCount);
                mColumnWidthChanged = false;
            }
        }

        @Override
        public void onLayoutChildren(RecyclerView.Recycler recycler, RecyclerView.State state) {
            measureChildren(recycler);
            super.onLayoutChildren(recycler, state);
        }
    }

    private static void log(String msg, Object... args) {
        if (DEBUG) {
            Log.d(TAG, String.format(msg, args));
        }
    }
}
