package com.xlythe.sms.fragment;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.xlythe.sms.R;
import com.xlythe.sms.StickerPanel;
import com.xlythe.sms.adapter.StickerAdapter;
import com.xlythe.sms.pojo.Sticker;
import com.xlythe.sms.view.PreviewDialog;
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
    }

    @MainThread
    @Override
    public void onUnavailable() {
        if (mRoot == null) return;
        setAttachmentRowHidden(false);
        mRoot.removeAllViews();
        mRoot.addView(builtInStickers(LayoutInflater.from(mRoot.getContext()), mRoot));
    }

    private View builtInStickers(LayoutInflater inflater, ViewGroup container) {
        ViewGroup rootView = (ViewGroup) inflater.inflate(R.layout.fragment_sticker, container, false);
        RecyclerView gridView = rootView.findViewById(R.id.content);
        gridView.setAdapter(new StickerAdapter(getContext(), new StickerAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Sticker sticker) {
                TextManager.getInstance(getContext()).send(new ImageAttachment(sticker.getUri(getContext()), Attachment.Type.HIGH_RES_IMAGE)).to(mText);
            }

            @Override
            public void onItemLongClick(Sticker sticker) {
                new PreviewDialog(getContext(), sticker.getThumbnail()).show();
            }
        }));
        gridView.setLayoutManager(new GridAutofitLayoutManager(getContext()));
        return rootView;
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
