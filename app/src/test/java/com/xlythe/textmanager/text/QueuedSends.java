package com.xlythe.textmanager.text;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Configuration;
import androidx.work.ListenableWorker;
import androidx.work.Worker;
import androidx.work.WorkerFactory;
import androidx.work.WorkerParameters;
import androidx.work.testing.SynchronousExecutor;
import androidx.work.testing.WorkManagerTestInitHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Catches the texts the app queues to send. Installed as the test WorkManager's worker factory, it
 * keeps each queued text and stands in for the worker that would send it, so nothing is sent.
 */
public final class QueuedSends extends WorkerFactory {
    // The texts queued so far, in order. Work runs on the calling thread, but the list is guarded
    // anyway, in case WorkManager hands it to a thread of its own.
    private final List<Text> texts = new ArrayList<>();

    private QueuedSends() {}

    /** Sets up the test WorkManager to catch what's queued from now on. */
    public static QueuedSends install(Context context) {
        QueuedSends sends = new QueuedSends();
        WorkManagerTestInitHelper.initializeTestWorkManager(context, new Configuration.Builder()
                .setExecutor(new SynchronousExecutor()).setWorkerFactory(sends).build());
        return sends;
    }

    /** Every text queued so far. */
    public synchronized List<Text> all() {
        return new ArrayList<>(texts);
    }

    @Override
    public ListenableWorker createWorker(@NonNull Context appContext, @NonNull String workerClassName,
                                         @NonNull WorkerParameters params) {
        byte[] bytes = params.getInputData().getByteArray("text");
        if (bytes != null) {
            synchronized (this) {
                texts.add(Text.fromBytes(bytes));
            }
        }
        return new Worker(appContext, params) {
            @NonNull
            @Override
            public Result doWork() {
                return Result.success();
            }
        };
    }
}
