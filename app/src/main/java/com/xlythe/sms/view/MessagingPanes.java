package com.xlythe.sms.view;

import android.content.Context;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;
import androidx.window.layout.FoldingFeature;

import com.google.android.material.navigationrail.NavigationRailView;
import com.xlythe.sms.R;
import com.xlythe.sms.util.SystemBars;

/** Places the inbox and the conversation side by side when the app window can fit both. */
public final class MessagingPanes extends ViewGroup {
    private static final int MIN_SPLIT_WIDTH_DP = 600;
    private static final int RAIL_WIDTH_DP = 80;
    private static final int INBOX_WIDTH_DP = 360;

    private final View rail;
    private final View inbox;
    private final View detail;
    private final View singlePane;
    private final int[] location = new int[2];
    @Nullable private Rect verticalFold;
    private boolean tabletop;
    private boolean split;
    private int foldLeft;
    private int foldRight;
    private int windowLeft;

    public MessagingPanes(Context context, View rail, View inbox, View detail, View singlePane) {
        super(context);
        this.rail = rail;
        this.inbox = inbox;
        this.detail = detail;
        this.singlePane = singlePane;
        setId(R.id.messaging_panes);
        setBackgroundResource(R.color.scheme_surface);
        addView(rail);
        addView(inbox);
        addView(detail);
    }

    public static boolean canSplit(int widthDp) {
        return widthDp >= MIN_SPLIT_WIDTH_DP;
    }

    public static View createRail(Context context, Runnable showMessages) {
        View root = LayoutInflater.from(context).inflate(R.layout.messaging_rail, null);
        NavigationRailView rail = root.findViewById(R.id.messaging_rail);
        SystemBars.fill(root.findViewById(R.id.rail_status_bar), Gravity.TOP);
        rail.getMenu().add(0, R.id.navigation_messages, 0, R.string.navigation_messages)
                .setIcon(R.drawable.ic_message);
        rail.setSelectedItemId(R.id.navigation_messages);
        rail.setOnItemReselectedListener(item -> showMessages.run());
        return root;
    }

    public boolean isSplit() {
        return split;
    }

    public void acceptFold(@Nullable FoldingFeature fold) {
        boolean horizontal = fold != null && fold.getOrientation() == FoldingFeature.Orientation.HORIZONTAL;
        tabletop = horizontal && fold.getState() == FoldingFeature.State.HALF_OPENED;
        verticalFold = fold != null && !horizontal ? new Rect(fold.getBounds()) : null;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int height = MeasureSpec.getSize(heightSpec);
        split = width >= pixels(MIN_SPLIT_WIDTH_DP) && !tabletop;
        rail.setVisibility(split ? VISIBLE : GONE);
        inbox.setVisibility(split || inbox == singlePane ? VISIBLE : GONE);
        detail.setVisibility(split || detail == singlePane ? VISIBLE : GONE);
        if (!split) {
            measurePane(singlePane, width, height);
        } else {
            splitAt(width);
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            int primaryWidth = rtl ? width - foldRight : foldLeft;
            int railWidth = Math.min(pixels(RAIL_WIDTH_DP), primaryWidth);
            measurePane(rail, railWidth, height);
            measurePane(inbox, Math.min(pixels(INBOX_WIDTH_DP), primaryWidth - railWidth), height);
            measurePane(detail, rtl ? foldLeft : width - foldRight, height);
        }
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left;
        int height = bottom - top;
        getLocationInWindow(location);
        if (windowLeft != location[0]) {
            windowLeft = location[0];
            if (verticalFold != null) post(this::requestLayout);
        }
        if (!split) {
            place(singlePane, 0, height);
        } else if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) {
            place(rail, width - rail.getMeasuredWidth(), height);
            place(inbox, width - rail.getMeasuredWidth() - inbox.getMeasuredWidth(), height);
            place(detail, 0, height);
        } else {
            place(rail, 0, height);
            place(inbox, rail.getMeasuredWidth(), height);
            place(detail, foldRight, height);
        }
    }

    private void splitAt(int width) {
        int near = verticalFold == null ? 0 : verticalFold.left - windowLeft;
        int far = verticalFold == null ? 0 : verticalFold.right - windowLeft;
        if (near > pixels(RAIL_WIDTH_DP) && far < width - pixels(RAIL_WIDTH_DP)) {
            foldLeft = near;
            foldRight = far;
        } else {
            // Without a hinge, the inbox always has 360 dp, in addition to the rail.
            int primaryWidth = pixels(RAIL_WIDTH_DP) + pixels(INBOX_WIDTH_DP);
            foldLeft = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? width - primaryWidth : primaryWidth;
            foldRight = foldLeft;
        }
    }

    private int pixels(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private static void measurePane(View pane, int width, int height) {
        pane.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    private static void place(View pane, int left, int height) {
        pane.layout(left, 0, left + pane.getMeasuredWidth(), height);
    }
}
