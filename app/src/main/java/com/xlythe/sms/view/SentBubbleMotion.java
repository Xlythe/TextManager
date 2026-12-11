package com.xlythe.sms.view;

import android.animation.ValueAnimator;
import android.content.ContentUris;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.Nullable;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.R;
import com.google.android.material.motion.MotionUtils;
import com.xlythe.sms.adapter.MessageAdapter;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Moves a newly stored conversation bubble from the Send button to its place in the list. */
public final class SentBubbleMotion {
    // The worker can outlive the composer or take time preparing an attachment.
    private static final long MAX_AGE_MS = 5000;
    private final ViewGroup overlayRoot;
    private final RecyclerView list;
    private final Map<String, Launch> waiting = new LinkedHashMap<>();
    private final ViewTreeObserver.OnPreDrawListener beforeDraw = this::animateStoredBubble;
    @Nullable private Flight flight;

    public SentBubbleMotion(ViewGroup overlayRoot, RecyclerView list) {
        this.overlayRoot = overlayRoot;
        this.list = list;
        overlayRoot.getViewTreeObserver().addOnPreDrawListener(beforeDraw);
    }

    /** Saves the actual Send button's bounds before the composer can change its size. */
    @Nullable
    public String capture(@Nullable View sendButton) {
        if (sendButton == null || !sendButton.isShown() || !sendButton.isLaidOut()
                || !overlayRoot.hasWindowFocus() || animationScale() <= 0f) {
            return null;
        }
        long now = SystemClock.uptimeMillis();
        waiting.values().removeIf(launch -> now - launch.startedAt > MAX_AGE_MS);
        String token = UUID.randomUUID().toString();
        waiting.put(token, new Launch(boundsOnScreen(sendButton), now));
        return token;
    }

    /** Associates the Send press with the provider row inserted by that particular worker. */
    public void onStored(@Nullable String token, @Nullable Uri row) {
        Launch launch = waiting.get(token);
        if (launch == null || row == null) return;
        String authority = row.getAuthority();
        if (!"sms".equals(authority) && !"mms".equals(authority)) return;
        try {
            long id = ContentUris.parseId(row);
            if (id < 0) return;
            launch.itemId = MessageAdapter.stableId(id, "mms".equals(authority));
        } catch (NumberFormatException invalidRow) {
            return;
        }
        list.invalidate();
    }

    public void clear() {
        waiting.clear();
        if (flight != null) flight.finish();
    }

    public void destroy() {
        clear();
        overlayRoot.getViewTreeObserver().removeOnPreDrawListener(beforeDraw);
    }

    private boolean animateStoredBubble() {
        if (waiting.isEmpty()) return true;
        float scale = animationScale();
        if (scale <= 0f || !overlayRoot.hasWindowFocus()) {
            clear();
            return true;
        }
        long now = SystemClock.uptimeMillis();
        Iterator<Launch> entries = waiting.values().iterator();
        while (entries.hasNext()) {
            Launch launch = entries.next();
            if (now - launch.startedAt > MAX_AGE_MS) {
                entries.remove();
            } else if (launch.itemId != RecyclerView.NO_ID) {
                RecyclerView.ViewHolder holder = list.findViewHolderForItemId(launch.itemId);
                if (holder instanceof MessageAdapter.MessageViewHolder && holder.itemView.isShown()) {
                    entries.remove();
                    launch(launch, (MessageAdapter.MessageViewHolder) holder, scale);
                }
            }
        }
        return true;
    }

    private void launch(Launch origin, MessageAdapter.MessageViewHolder holder, float scale) {
        if (flight != null) flight.finish();
        View[] bubbles = holder.bubbleViews();
        Rect destination = new Rect();
        for (View bubble : bubbles) {
            if (bubble.isShown()) destination.union(boundsOnScreen(bubble));
        }
        // Long messages may be taller than the viewport. Capture the part that is on screen.
        if (!destination.intersect(boundsOnScreen(list))) return;
        Bitmap snapshot = Bitmap.createBitmap(destination.width(), destination.height(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(snapshot);
        for (View bubble : bubbles) {
            if (!bubble.isShown()) continue;
            Rect box = boundsOnScreen(bubble);
            canvas.save();
            canvas.translate(box.left - destination.left, box.top - destination.top);
            bubble.draw(canvas);
            canvas.restore();
        }
        BitmapDrawable bubble = new BitmapDrawable(overlayRoot.getResources(), snapshot);
        bubble.setFilterBitmap(true);
        float startScale = Math.min(origin.button.width() / (float) destination.width(),
                origin.button.height() / (float) destination.height());
        startScale = Math.min(startScale, .5f);
        int halfWidth = Math.max(1, Math.round(destination.width() * startScale / 2f));
        int halfHeight = Math.max(1, Math.round(destination.height() * startScale / 2f));
        Rect start = new Rect(origin.button.centerX() - halfWidth, origin.button.centerY() - halfHeight,
                origin.button.centerX() + halfWidth, origin.button.centerY() + halfHeight);
        Rect root = boundsOnScreen(overlayRoot);
        start.offset(-root.left, -root.top);
        destination.offset(-root.left, -root.top);
        flight = new Flight(holder.itemView, bubble, start, destination, scale);
        flight.start();
    }

    private float animationScale() {
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return 0f;
        return Settings.Global.getFloat(overlayRoot.getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    private static Rect boundsOnScreen(View view) {
        int[] position = new int[2];
        view.getLocationOnScreen(position);
        return new Rect(position[0], position[1], position[0] + view.getWidth(), position[1] + view.getHeight());
    }

    private static SpringAnimation spring(Context context, int attr, int fallback, float scale) {
        SpringForce force = MotionUtils.resolveThemeSpringForce(context, attr, fallback).setFinalPosition(1f);
        // AndroidX reads the duration scale itself on Android 13 and later.
        if (Build.VERSION.SDK_INT < 33) {
            float durationScale = Math.max(.01f, scale);
            force.setStiffness(force.getStiffness() / (durationScale * durationScale));
        }
        return new SpringAnimation(new FloatValueHolder(0f)).setSpring(force).setMinimumVisibleChange(.002f);
    }

    private static int interpolate(int start, int end, float fraction) {
        return Math.round(start + (end - start) * fraction);
    }

    private static final class Launch {
        final Rect button;
        final long startedAt;
        long itemId = RecyclerView.NO_ID;

        Launch(Rect button, long startedAt) {
            this.button = button;
            this.startedAt = startedAt;
        }
    }

    private final class Flight implements View.OnAttachStateChangeListener {
        final View row;
        final float rowAlpha;
        final BitmapDrawable bubble;
        final SpringAnimation spatial;
        final SpringAnimation effects;

        Flight(View row, BitmapDrawable bubble, Rect start, Rect end, float scale) {
            this.row = row;
            this.rowAlpha = row.getAlpha();
            this.bubble = bubble;
            Context context = overlayRoot.getContext();
            spatial = spring(context, R.attr.motionSpringFastSpatial,
                    R.style.Motion_Material3_Spring_Standard_Fast_Spatial, scale);
            effects = spring(context, R.attr.motionSpringFastEffects,
                    R.style.Motion_Material3_Spring_Standard_Fast_Effects, scale);
            bubble.setBounds(start);
            bubble.setAlpha(140);
            spatial.addUpdateListener((animation, fraction, velocity) -> bubble.setBounds(
                    interpolate(start.left, end.left, fraction), interpolate(start.top, end.top, fraction),
                    interpolate(start.right, end.right, fraction), interpolate(start.bottom, end.bottom, fraction)));
            effects.addUpdateListener((animation, fraction, velocity) -> bubble.setAlpha(
                    interpolate(140, 255, Math.max(0f, Math.min(fraction, 1f)))));
            spatial.addEndListener((animation, cancelled, value, velocity) -> finish());
        }

        void start() {
            row.setAlpha(0f);
            row.addOnAttachStateChangeListener(this);
            overlayRoot.getOverlay().add(bubble);
            effects.start();
            spatial.start();
        }

        void finish() {
            if (flight != this) return;
            flight = null;
            spatial.cancel();
            effects.cancel();
            overlayRoot.getOverlay().remove(bubble);
            row.removeOnAttachStateChangeListener(this);
            row.setAlpha(rowAlpha);
        }

        @Override public void onViewAttachedToWindow(View view) {}
        @Override public void onViewDetachedFromWindow(View view) { finish(); }
    }
}
