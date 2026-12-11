package com.xlythe.sms.view;

import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter;
import androidx.window.layout.DisplayFeature;
import androidx.window.layout.FoldingFeature;
import androidx.window.layout.WindowInfoTracker;
import androidx.window.layout.WindowLayoutInfo;

/** Delivers the fold in the activity's window while the activity is visible. */
public final class FoldObserver implements DefaultLifecycleObserver {
    private final FragmentActivity activity;
    private final WindowInfoTrackerCallbackAdapter tracker;
    private final Consumer<WindowLayoutInfo> listener;

    public static void observe(FragmentActivity activity, Consumer<FoldingFeature> onFold) {
        activity.getLifecycle().addObserver(new FoldObserver(activity, onFold));
    }

    private FoldObserver(FragmentActivity activity, Consumer<FoldingFeature> onFold) {
        this.activity = activity;
        tracker = new WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(activity));
        listener = layout -> {
            for (DisplayFeature feature : layout.getDisplayFeatures()) {
                if (feature instanceof FoldingFeature) {
                    onFold.accept((FoldingFeature) feature);
                    return;
                }
            }
            onFold.accept(null);
        };
    }

    @Override
    public void onStart(LifecycleOwner owner) {
        tracker.addWindowLayoutInfoListener(activity, ContextCompat.getMainExecutor(activity), listener);
    }

    @Override
    public void onStop(LifecycleOwner owner) {
        tracker.removeWindowLayoutInfoListener(listener);
    }
}
