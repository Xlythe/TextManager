package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.xlythe.textmanager.text.mms.MmsPduStore;

import androidx.work.Configuration;
import androidx.work.Data;
import androidx.work.ListenableWorker;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.testing.SynchronousExecutor;
import androidx.work.testing.TestListenableWorkerBuilder;
import androidx.work.testing.WorkManagerTestInitHelper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;

import java.util.List;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class MmsReceiveServiceWorkTest {
    private final Context context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        ((ShadowApplication) Shadow.extract(RuntimeEnvironment.getApplication())).grantPermissions(Manifest.permission.RECEIVE_MMS);
        Configuration configuration = new Configuration.Builder()
                .setExecutor(new SynchronousExecutor())
                .build();
        WorkManagerTestInitHelper.initializeTestWorkManager(context, configuration);
    }

    @Test
    public void retriedDownloadCallbackWithoutNotificationPduQueuesWork() throws Exception {
        // A tap-to-retry download carries the message row, not the original WAP push.
        Intent callback = new Intent(context, MmsReceiveService.MmsDownloadedReceiver.class)
                .setData(MmsPduStore.create(context))
                .putExtra("message_uri", "content://mms/inbox/42");

        new MmsReceiveService.MmsDownloadedReceiver().onReceive(context, callback);

        assertEquals(1, queuedDownloads().size());
    }

    @Test
    public void oversizedPushIsQueuedThroughAFile() throws Exception {
        Intent push = new Intent().putExtra("data", new byte[Data.MAX_DATA_BYTES + 1]);

        MmsReceiveService.schedule(context, push);

        assertEquals(1, queuedDownloads().size());
    }

    @Test
    public void malformedNotificationFailsWithoutCrashing() {
        Data input = new Data.Builder()
                .putByteArray("notification_pdu", new byte[] {1, 2, 3})
                .build();
        MmsReceiveService worker = TestListenableWorkerBuilder
                .from(context, MmsReceiveService.class)
                .setInputData(input)
                .build();

        assertEquals(ListenableWorker.Result.failure(), worker.doWork());
    }

    @Test
    public void missingDownloadSourceFailsWithoutCrashing() {
        MmsReceiveService worker = TestListenableWorkerBuilder
                .from(context, MmsReceiveService.class)
                .build();

        assertEquals(ListenableWorker.Result.failure(), worker.doWork());
    }

    @Test
    public void failedCarrierCallbackUpdatesOnlyItsInboxRowAndReleasesItsPdu() throws Exception {
        Uri failed = MmsPduStore.create(context);
        Uri pending = MmsPduStore.write(context, new byte[]{7});
        Uri row = Uri.parse("content://mms/inbox/42");

        assertEquals(ListenableWorker.Result.failure(), complete(failed, row, Activity.RESULT_CANCELED));
        ShadowContentResolver provider = Shadow.extract(context.getContentResolver());
        assertEquals(1, provider.getUpdateStatements().size());
        ShadowContentResolver.UpdateStatement update = provider.getUpdateStatements().get(0);
        assertEquals(row, update.getUri());
        assertEquals(Integer.valueOf(Mock.Telephony.Sms.Sent.STATUS_FAILED), update.getContentValues().getAsInteger(Mock.Telephony.Mms.STATUS));
        assertTrue(update.getContentValues().getAsLong(Mock.Telephony.Mms.DATE) > 0);
        assertFalse(MmsPduStore.delete(context, failed));
        assertEquals(7, MmsPduStore.read(context, pending)[0]);
    }

    @Test
    public void successfulCarrierResultWithMalformedPduFailsAndCleansUp() throws Exception {
        Uri invalid = MmsPduStore.write(context, new byte[]{1, 2, 3});
        assertEquals(ListenableWorker.Result.failure(), complete(invalid,
                Uri.parse("content://mms/inbox/43"), Activity.RESULT_OK));
        assertFalse(MmsPduStore.delete(context, invalid));
    }

    @Test
    public void successfulDownloadCompletesTheOriginalRowAndReleasesThePdu() throws Exception {
        byte[] retrieveConfirmation = {(byte) 0x8c, (byte) 0x84, (byte) 0x8d, (byte) 0x92,
                (byte) 0x85, 1, 17, (byte) 0x84, (byte) 0xa3, 1, 1, 2, (byte) 0x83, 'o', 'k'};
        Uri pdu = MmsPduStore.write(context, retrieveConfirmation);
        Uri row = Uri.parse("content://mms/inbox/42");
        assertEquals(ListenableWorker.Result.success(), complete(pdu, row, Activity.RESULT_OK));
        ShadowContentResolver provider = Shadow.extract(context.getContentResolver());
        ShadowContentResolver.UpdateStatement completed = provider.getUpdateStatements()
                .get(provider.getUpdateStatements().size() - 1);
        assertEquals(row, completed.getUri());
        assertEquals(Integer.valueOf(Mock.Telephony.Sms.Sent.STATUS_COMPLETE),
                completed.getContentValues().getAsInteger(Mock.Telephony.Mms.STATUS));
        assertFalse(MmsPduStore.delete(context, pdu));
    }

    private List<WorkInfo> queuedDownloads() throws Exception {
        return WorkManager.getInstance(context).getWorkInfosByTag(MmsReceiveService.WORK_TAG).get(5, TimeUnit.SECONDS);
    }

    private ListenableWorker.Result complete(Uri pdu, Uri row, int result) {
        Data input = new Data.Builder().putString("raw_pdu_uri", pdu.toString())
                .putString("message_uri", row.toString()).putInt("result_code", result).build();
        return TestListenableWorkerBuilder.from(context, MmsReceiveService.class)
                .setInputData(input).build().doWork();
    }
}
