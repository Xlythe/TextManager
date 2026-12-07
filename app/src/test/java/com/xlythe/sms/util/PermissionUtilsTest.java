package com.xlythe.sms.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;

@RunWith(RobolectricTestRunner.class)
public class PermissionUtilsTest {
    // Holds the permissions a test grants.
    private final Application context = RuntimeEnvironment.getApplication();

    @Test
    public void everyPermissionMustBeGranted() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.READ_SMS);

        assertTrue(PermissionUtils.hasPermissions(context));
        assertTrue(PermissionUtils.hasPermissions(context, Manifest.permission.READ_SMS));
        assertFalse(PermissionUtils.hasPermissions(context, Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS));
    }
}
