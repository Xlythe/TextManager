package com.xlythe.sms.view;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;
import androidx.window.layout.FoldingFeature;

/** On a horizontal fold, keeps the transcript and the active composer in separate halves. */
public final class TabletopConversation extends LinearLayout {
    private final int[] location = new int[2];
    @Nullable private Rect hinge;
    private boolean positionKnown;
    private boolean tabletop;
    private int windowTop;

    public TabletopConversation(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    public void acceptFold(@Nullable FoldingFeature fold) {
        boolean tabletop = fold != null && fold.getOrientation() == FoldingFeature.Orientation.HORIZONTAL
                && fold.getState() == FoldingFeature.State.HALF_OPENED;
        hinge = tabletop ? new Rect(fold.getBounds()) : null;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int height = MeasureSpec.getSize(heightSpec);
        tabletop = positionKnown && hinge != null
                && hinge.top > windowTop && hinge.bottom < windowTop + height;
        if (!tabletop) {
            super.onMeasure(widthSpec, heightSpec);
            return;
        }
        int transcriptHeight = hinge.top - windowTop;
        int composerSpace = windowTop + height - hinge.bottom;
        getChildAt(0).measure(widthSpec, MeasureSpec.makeMeasureSpec(transcriptHeight, MeasureSpec.EXACTLY));
        for (int index = 1; index < getChildCount(); index++) {
            View composer = getChildAt(index);
            if (composer.getVisibility() != GONE) {
                int maxHeight = MeasureSpec.makeMeasureSpec(composerSpace, MeasureSpec.AT_MOST);
                composer.measure(widthSpec, getChildMeasureSpec(maxHeight, 0, composer.getLayoutParams().height));
            }
        }
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        getLocationInWindow(location);
        if (!positionKnown || windowTop != location[1]) {
            positionKnown = true;
            windowTop = location[1];
            if (hinge != null) post(this::requestLayout);
        }
        if (!tabletop) {
            super.onLayout(changed, left, top, right, bottom);
            return;
        }
        int width = right - left;
        int height = bottom - top;
        View transcript = getChildAt(0);
        transcript.layout(0, 0, width, transcript.getMeasuredHeight());
        for (int index = 1; index < getChildCount(); index++) {
            View composer = getChildAt(index);
            if (composer.getVisibility() != GONE) {
                composer.layout(0, height - composer.getMeasuredHeight(), width, height);
            }
        }
    }
}
