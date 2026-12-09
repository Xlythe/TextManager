package com.xlythe.sms.decoration;

import com.xlythe.messaging.theme.ThemedMessagingActivity;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

public class ThreadsItemDecoration extends RecyclerView.ItemDecoration {

    private static final int[] ATTRS = new int[]{android.R.attr.listDivider};

    private final Drawable mDivider;

    /**
     * Default divider will be used
     */
    public ThreadsItemDecoration(Context context) {
        final TypedArray styledAttributes = context.obtainStyledAttributes(ATTRS);
        mDivider = styledAttributes.getDrawable(0);
        styledAttributes.recycle();
    }

    /**
     * Custom divider will be used
     */
    public ThreadsItemDecoration(Context context, int resId) {
        mDivider = ContextCompat.getDrawable(context, resId);
        if (mDivider != null && context instanceof ThemedMessagingActivity) {
            ThemedMessagingActivity activity = (ThemedMessagingActivity) context;
            if (activity.messagingTheme() != null) {
                mDivider.mutate().setTint(activity.messagingTheme().color("divider"));
            }
        }
    }

    @Override
    public void onDrawOver(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        super.onDrawOver(c, parent, state);
        int left = parent.getPaddingLeft();
        int right = parent.getWidth() - parent.getPaddingRight();
        int childCount = parent.getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = parent.getChildAt(i);
            View childBottom = parent.getChildAt(i+1);
            if (!(child instanceof TextView) && !(childBottom instanceof TextView)) {
                RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) child.getLayoutParams();

                int top = child.getBottom() + params.bottomMargin;
                int bottom = top + mDivider.getIntrinsicHeight();

                mDivider.setBounds(left, top, right, bottom);
                mDivider.draw(c);
            }
        }
    }
}
