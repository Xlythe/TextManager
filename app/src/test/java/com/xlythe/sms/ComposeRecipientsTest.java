package com.xlythe.sms;

import static android.os.Looper.getMainLooper;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;

import androidx.test.platform.app.InstrumentationRegistry;

import com.xlythe.sms.view.ContactEditText;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;

/** The new-message screen's To field opens the contact search when the user taps it. */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class ComposeRecipientsTest {
    // The application the screen runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        TelephonyTestSetup.install(context);
        // A finger on the screen: from Android 9 nothing has focus until the user taps something.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
    }

    @Test
    public void oneTapOnToOpensTheContactSearch() {
        ActivityController<ComposeActivity> controller =
                Robolectric.buildActivity(ComposeActivity.class).setup().windowFocusChanged(true);
        ComposeActivity activity = controller.get();
        ContactEditText contacts = activity.findViewById(R.id.contacts);
        // Robolectric's API 34 window focuses the first field even in touch mode; a phone doesn't.
        contacts.clearFocus();
        assertTrue("Not in touch mode", contacts.isInTouchMode());
        assertFalse("To has focus before the tap", contacts.isFocused());

        tap(contacts);

        ShadowActivity.IntentForResult search = shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull("One tap on To left the screen as it was", search);
        assertEquals(ContactSearchActivity.class.getName(), search.intent.getComponent().getClassName());
        assertNull("One tap opened the search twice", shadowOf(activity).getNextStartedActivityForResult());
        controller.pause().stop().destroy();
    }

    @Test
    @Config(sdk = 29)
    public void contactSearchOpensWithoutASharedElementWhenAnimationsAreOff() {
        Settings.Global.putFloat(context.getContentResolver(), Settings.Global.TRANSITION_ANIMATION_SCALE, 0f);
        try (ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class).setup()) {
            ComposeActivity activity = controller.get();
            activity.findViewById(R.id.contacts).performClick();

            ShadowActivity.IntentForResult search = shadowOf(activity).getNextStartedActivityForResult();
            assertNotNull(search);
            assertEquals(ContactSearchActivity.class.getName(), search.intent.getComponent().getClassName());
            assertNull(search.options);
        }
    }

    @Test
    public void theFieldTheWindowFocusesAsItOpensWaitsForTheUser() {
        ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class)
                .create().start().postCreate(null).resume();
        ComposeActivity activity = controller.get();
        ContactEditText contacts = activity.findViewById(R.id.contacts);

        // As the window does before Android 9, or without touch, while it lays the screen out.
        contacts.requestFocus();
        controller.visible().windowFocusChanged(true);
        shadowOf(getMainLooper()).idle();

        assertTrue(contacts.isFocused());
        assertNull(shadowOf(activity).getNextStartedActivityForResult());
        controller.pause().stop().destroy();
    }

    /** A finger down and up on the middle of the view. */
    private static void tap(View view) {
        long now = SystemClock.uptimeMillis();
        float x = view.getWidth() / 2f;
        float y = view.getHeight() / 2f;
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0));
        view.dispatchTouchEvent(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0));
        shadowOf(getMainLooper()).idle();
    }
}
