package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;

import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.view.ContactEditText;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowActivity;

/** A contact search that comes back without contacts leaves the screen as it was. */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class ContactSearchResultTest {
    // The application the screens run in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        TelephonyTestSetup.install(context);
    }

    @Test
    public void composeKeepsItsRecipients() {
        ActivityController<ComposeActivity> controller = Robolectric.buildActivity(ComposeActivity.class).setup();
        ComposeActivity activity = controller.get();
        ContactEditText contacts = activity.findViewById(R.id.contacts);
        contacts.performClick();

        returnWithoutData(activity);

        assertTrue(contacts.getContacts().isEmpty());
        controller.pause().stop().destroy();
    }

    @Test
    public void sharingKeepsItsSelection() {
        Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Hello");
        ActivityController<ShareMediaActivity> controller =
                Robolectric.buildActivity(ShareMediaActivity.class, share).setup();
        ShareMediaActivity activity = controller.get();
        ShadowActivity shadow = Shadow.extract(activity);
        shadow.clickMenuItem(R.id.action_search);

        returnWithoutData(activity);

        RecyclerView selected = activity.findViewById(R.id.icon_list);
        assertEquals(0, selected.getAdapter().getItemCount());
        controller.pause().stop().destroy();
    }

    /** Finishes the contact search the screen just opened with OK but no result data. */
    private static void returnWithoutData(Activity activity) {
        ShadowActivity shadow = Shadow.extract(activity);
        ShadowActivity.IntentForResult search = shadow.getNextStartedActivityForResult();
        assertEquals(ContactSearchActivity.class.getName(), search.intent.getComponent().getClassName());
        shadow.receiveResult(search.intent, Activity.RESULT_OK, null);
    }
}
