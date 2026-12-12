package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.telephony.SubscriptionManager;
import android.widget.EditText;
import android.widget.ListView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;

import com.xlythe.sms.view.ContactEditText;
import com.xlythe.textmanager.text.QueuedSends;
import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowSubscriptionManager;

import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29, shadows = ShadowTextManager.class)
public class ComposeDraftTest {
    private final Application context = RuntimeEnvironment.getApplication();
    private QueuedSends sends;

    @Before
    public void setUp() {
        TelephonyTestSetup.install(context);
        sends = QueuedSends.install(context);
    }

    @Test
    public void reopeningNewMessageRestoresTextAndBothRecipientChips() {
        String addresses;
        try (ActivityController<ComposeActivity> first = openNewMessage()) {
            address(first.get());
            body(first.get()).setText("See you at noon.\nI’ll bring lunch.");
            addresses = recipients(first.get()).getText().toString();
            assertEquals(addresses, Drafts.getNewMessage(context).recipients);
            assertEquals(body(first.get()).getText().toString(), Drafts.getNewMessage(context).body);
        }

        try (ActivityController<ComposeActivity> reopened = openNewMessage()) {
            EditText editor = body(reopened.get());
            assertEquals("See you at noon.\nI’ll bring lunch.", editor.getText().toString());
            assertEquals(editor.length(), editor.getSelectionStart());
            assertEquals(addresses, recipients(reopened.get()).getText().toString());
            assertEquals(2, recipients(reopened.get()).getContacts().size());
        }
    }

    @Test
    public void sendingClearsTheNewMessageDraftAndKeepsExistingConversationDrafts() {
        Drafts.put(context, "42", "Existing conversation draft");
        try (ActivityController<ComposeActivity> compose = openNewMessage()) {
            address(compose.get());
            body(compose.get()).setText("See you at noon.");
            send(compose.get());
            assertTrue(compose.get().isFinishing());
        }

        try (ActivityController<ComposeActivity> reopened = openNewMessage()) {
            assertEquals("", body(reopened.get()).getText().toString());
            assertTrue(recipients(reopened.get()).getContacts().isEmpty());
        }
        assertEquals("Existing conversation draft", Drafts.get(context, "42"));
    }

    @Test
    public void choosingASimSendsTheDraftOnThatLineAndCancelKeepsIt() {
        ShadowSubscriptionManager subscriptions = Shadow.extract(context.getSystemService(SubscriptionManager.class));
        subscriptions.setActiveSubscriptionInfos(
                ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder().setId(4)
                        .setSimSlotIndex(0).setDisplayName("Personal").buildSubscriptionInfo(),
                ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder().setId(7)
                        .setSimSlotIndex(1).setDisplayName("Work").buildSubscriptionInfo());
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        try (ActivityController<ComposeActivity> compose = openNewMessage()) {
            ComposeActivity activity = compose.get();
            recipients(activity).setContacts(Arrays.asList(TextManager.getInstance(activity)
                    .lookupContact("+16505550123")));
            body(activity).setText("See you at noon.");

            send(activity);
            ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(activity.isFinishing());
            assertEquals("See you at noon.", Drafts.getNewMessage(context).body);
            assertTrue(sends.all().isEmpty());

            send(activity);
            ListView lines = ((AlertDialog) ShadowDialog.getLatestDialog()).getListView();
            lines.performItemClick(null, 1, lines.getAdapter().getItemId(1));
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(activity.isFinishing());
            assertEquals(1, sends.all().size());
            Text queued = sends.all().get(0);
            assertEquals(7, queued.getSubscriptionId());
            assertEquals("See you at noon.", queued.getBody());
            assertFalse(queued.isMms());
            assertEquals("", Drafts.getNewMessage(context).body);
        }
    }

    @Test
    public void anSmsLinkUsesItsOwnTextAndRecipientsWithoutChangingTheDraft() {
        String savedAddresses;
        try (ActivityController<ComposeActivity> compose = openNewMessage()) {
            address(compose.get());
            savedAddresses = recipients(compose.get()).getText().toString();
            body(compose.get()).setText("My in-app draft");
        }

        Intent smsLink = new Intent(Intent.ACTION_SENDTO, Uri.parse("sms:+16505550163?body=Link%20text"),
                context, ComposeActivity.class);
        try (ActivityController<ComposeActivity> external = Robolectric.buildActivity(
                ComposeActivity.class, smsLink).setup()) {
            assertEquals("Link text", body(external.get()).getText().toString());
            assertEquals(1, recipients(external.get()).getContacts().size());
            body(external.get()).setText("Edited link text");
            send(external.get());
        }

        try (ActivityController<ComposeActivity> reopened = openNewMessage()) {
            assertEquals("My in-app draft", body(reopened.get()).getText().toString());
            assertEquals(savedAddresses, recipients(reopened.get()).getText().toString());
        }
    }

    @Test
    public void sendingFromAnOlderWindowKeepsTheNewerDraft() {
        try (ActivityController<ComposeActivity> older = openNewMessage()) {
            address(older.get());
            body(older.get()).setText("Earlier text");
            try (ActivityController<ComposeActivity> newer = openNewMessage()) {
                body(newer.get()).setText("Later edit");
                send(older.get());
            }
        }

        try (ActivityController<ComposeActivity> reopened = openNewMessage()) {
            assertEquals("Later edit", body(reopened.get()).getText().toString());
            assertEquals(2, recipients(reopened.get()).getContacts().size());
        }
    }

    private ActivityController<ComposeActivity> openNewMessage() {
        return Robolectric.buildActivity(ComposeActivity.class,
                new Intent(context, ComposeActivity.class)).setup();
    }

    private static EditText body(ComposeActivity activity) {
        return activity.findViewById(R.id.message);
    }

    private static ContactEditText recipients(ComposeActivity activity) {
        return activity.findViewById(R.id.contacts);
    }

    private static void address(ComposeActivity activity) {
        TextManager contacts = TextManager.getInstance(activity);
        recipients(activity).setContacts(Arrays.asList(contacts.lookupContact("+16505550123"),
                contacts.lookupContact("+16505550142")));
    }

    private static void send(ComposeActivity activity) {
        shadowOf(Looper.getMainLooper()).idle();
        Toolbar toolbar = activity.findViewById(R.id.toolbar);
        assertTrue(toolbar.getMenu().performIdentifierAction(R.id.action_send, 0));
    }
}
