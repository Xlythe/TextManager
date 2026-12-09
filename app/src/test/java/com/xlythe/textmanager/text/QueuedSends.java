package com.xlythe.textmanager.text;

import android.content.Context;

import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.impl.WorkManagerImpl;
import androidx.work.impl.model.WorkSpec;
import androidx.work.impl.model.WorkSpecDao;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * The texts the app queued to send, read back from WorkManager's queue. The test must have set up
 * the test WorkManager with an executor that runs nothing, so the queue keeps what was sent.
 */
public final class QueuedSends {
    private QueuedSends() {}

    /** Every text queued so far. */
    public static List<Text> all(Context context) throws Exception {
        List<WorkInfo> work = WorkManager.getInstance(context).getWorkInfosByTag(SendService.WORK_TAG)
                .get(5, TimeUnit.SECONDS);
        WorkSpecDao specs = WorkManagerImpl.getInstance(context).getWorkDatabase().workSpecDao();
        List<Text> texts = new ArrayList<>();
        for (WorkInfo info : work) {
            WorkSpec spec = specs.getWorkSpec(info.getId().toString());
            texts.add(Text.fromBytes(spec.input.getByteArray("text")));
        }
        return texts;
    }
}
