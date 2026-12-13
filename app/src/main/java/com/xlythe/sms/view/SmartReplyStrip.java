package com.xlythe.sms.view;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import com.google.android.material.chip.Chip;

import java.util.List;
import java.util.function.Consumer;

/** A scrollable row of reply choices that shares the app's light, dark, and custom themes. */
public final class SmartReplyStrip extends HorizontalScrollView {
    private final LinearLayout replies;

    public SmartReplyStrip(Context context, AttributeSet attrs) {
        super(context, attrs);
        setHorizontalScrollBarEnabled(false);
        replies = new LinearLayout(context);
        replies.setOrientation(LinearLayout.HORIZONTAL);
        addView(replies, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    public void setReplies(List<String> suggestions, Consumer<String> selected) {
        replies.removeAllViews();
        int spacing = Math.round(4 * getResources().getDisplayMetrics().density);
        int target = Math.round(48 * getResources().getDisplayMetrics().density);
        for (String suggestion : suggestions) {
            if (suggestion.trim().isEmpty()) continue;
            Chip chip = new Chip(getContext());
            chip.setText(suggestion);
            chip.setCheckable(false);
            chip.ensureAccessibleTouchTarget(target);
            chip.setOnClickListener(view -> selected.accept(suggestion));
            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            params.setMarginEnd(spacing);
            replies.addView(chip, params);
        }
        scrollTo(0, 0);
    }

    public boolean hasReplies() {
        return replies.getChildCount() != 0;
    }
}
