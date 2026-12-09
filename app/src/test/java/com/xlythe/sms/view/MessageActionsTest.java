package com.xlythe.sms.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.Dialog;
import android.app.role.RoleManager;
import android.content.ClipboardManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.xlythe.sms.MessageActivity;
import com.xlythe.sms.R;
import com.xlythe.sms.adapter.MessageAdapter;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.TestThreads;
import com.xlythe.textmanager.text.Text;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowRoleManager;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A long-press on a message lifts it over the conversation, with a card of what can be done with it,
 * instead of the old action bar. The role checks need Android 10's RoleManager.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class}, qualifiers = "w411dp-h891dp", minSdk = 29)
public class MessageActionsTest {
    // The message long-pressed: one sent as SMS, with text.
    private static final Text MESSAGE = new Text.DebugBuilder()
            .setThreadId(42).setSender("+16505550123").message("see you at noon").build();

    // The application the activity runs in.
    private final Application context = RuntimeEnvironment.getApplication();

    // The messages the app deleted, as the URIs it asked the SMS provider to delete.
    private final List<Uri> deleted = new ArrayList<>();

    // The conversation the test opened.
    private ActivityController<MessageActivity> controller;

    @Before
    public void setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS);
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        roles().addAvailableRole(RoleManager.ROLE_SMS);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            Messages provider = new Messages(deleted);
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
    }

    @After
    public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
    }

    @Test
    public void aLongPressLiftsTheMessageWithItsActionsUnderIt() {
        MessageActivity activity = open(/* isDefault= */ true);
        View bubble = bubble(activity, Gravity.TOP | Gravity.END);

        assertTrue(activity.onItemLongClicked(MESSAGE, bubble));
        idle();

        Dialog card = ShadowDialog.getLatestDialog();
        assertNotNull(card);
        assertTrue(card.isShowing());
        View lifted = card.findViewById(R.id.message_actions_lifted);
        assertEquals(bubble.getWidth(), lifted.getWidth());
        assertEquals(bubble.getHeight(), lifted.getHeight());
        assertEquals(onScreen(bubble)[0], onScreen(lifted)[0]);
        assertEquals(onScreen(bubble)[1], onScreen(lifted)[1]);
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_copy).getVisibility());
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_delete).getVisibility());
        View actions = card.findViewById(R.id.message_actions_card);
        assertTrue("The card is under the message", onScreen(actions)[1] >= onScreen(lifted)[1] + lifted.getHeight());
        assertEquals("A sent message's card lines up with its end",
                onScreen(lifted)[0] + lifted.getWidth(), onScreen(actions)[0] + actions.getWidth());
    }

    @Test
    public void aMessageNearTheBottomHasItsActionsOverIt() {
        MessageActivity activity = open(/* isDefault= */ true);
        View bubble = bubble(activity, Gravity.BOTTOM | Gravity.END);

        activity.onItemLongClicked(MESSAGE, bubble);
        idle();

        Dialog card = ShadowDialog.getLatestDialog();
        View lifted = card.findViewById(R.id.message_actions_lifted);
        View actions = card.findViewById(R.id.message_actions_card);
        assertTrue(onScreen(actions)[1] + actions.getHeight() <= onScreen(lifted)[1]);
    }

    @Test
    public void onlyTheDefaultSmsAppOffersDelete() {
        MessageActivity activity = open(/* isDefault= */ false);

        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();

        Dialog card = ShadowDialog.getLatestDialog();
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_copy).getVisibility());
        assertEquals(View.GONE, card.findViewById(R.id.action_delete).getVisibility());
    }

    @Test
    public void copyPutsTheTextOnTheClipboardAndConfirmsItOnce() {
        MessageActivity activity = open(/* isDefault= */ true);
        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();
        Dialog card = ShadowDialog.getLatestDialog();

        card.findViewById(R.id.action_copy).performClick();
        idle();

        assertFalse(card.isShowing());
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        assertEquals("see you at noon", clipboard.getPrimaryClip().getItemAt(0).getText().toString());
        assertNull("No toast", ShadowToast.getLatestToast());
        TextView snackbar = activity.getWindow().getDecorView()
                .findViewById(com.google.android.material.R.id.snackbar_text);
        if (Build.VERSION.SDK_INT >= 33) {
            assertNull("The system confirms a copy itself", snackbar);
        } else {
            assertNotNull(snackbar);
            assertEquals(activity.getString(R.string.message_text_copied), snackbar.getText().toString());
        }
    }

    @Test
    public void deleteDeletesTheMessage() {
        MessageActivity activity = open(/* isDefault= */ true);
        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();
        Dialog card = ShadowDialog.getLatestDialog();

        card.findViewById(R.id.action_delete).performClick();
        idle();

        assertFalse(card.isShowing());
        assertEquals(Collections.singletonList(Uri.parse("content://sms/" + MESSAGE.getId())), deleted);
    }

    @Test
    public void aTapOutsideTheCardClosesIt() {
        MessageActivity activity = open(/* isDefault= */ true);
        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();
        Dialog card = ShadowDialog.getLatestDialog();

        card.findViewById(R.id.message_actions).performClick();
        idle();

        assertFalse(card.isShowing());
        assertTrue(deleted.isEmpty());
    }

    @Test
    public void theConversationRecedesBehindTheCard() {
        MessageActivity activity = open(/* isDefault= */ true);
        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();

        View veil = ShadowDialog.getLatestDialog().findViewById(R.id.message_actions);
        // From Android 12 the conversation blurs behind a light veil; before, the veil does it all.
        int expected = ContextCompat.getColor(activity, Build.VERSION.SDK_INT >= 31
                ? R.color.message_actions_veil : R.color.message_actions_veil_opaque);
        assertEquals(expected, ((ColorDrawable) veil.getBackground()).getColor());
    }

    @Test
    public void theActionsShowTheirIcons() {
        MessageActivity activity = open(/* isDefault= */ true);
        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();
        Dialog card = ShadowDialog.getLatestDialog();

        assertNotNull(((TextView) card.findViewById(R.id.action_copy)).getCompoundDrawablesRelative()[0]);
        assertNotNull(((TextView) card.findViewById(R.id.action_delete)).getCompoundDrawablesRelative()[0]);
    }

    @Test
    public void theSystemBarIconsTurnDarkOverTheLightVeil() {
        MessageActivity activity = open(/* isDefault= */ true);
        WindowInsetsControllerCompat conversationBars =
                WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView());
        boolean conversationIcons = conversationBars.isAppearanceLightStatusBars();

        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();

        WindowInsetsControllerCompat bars = barsOf(ShadowDialog.getLatestDialog());
        assertTrue(bars.isAppearanceLightStatusBars());
        assertTrue(bars.isAppearanceLightNavigationBars());
        // The conversation's own bars are left as they were, for when the card closes.
        assertEquals(conversationIcons, conversationBars.isAppearanceLightStatusBars());
    }

    @Test
    @Config(qualifiers = "+night")
    public void theSystemBarIconsStayLightOverTheDarkVeil() {
        MessageActivity activity = open(/* isDefault= */ true);
        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();

        WindowInsetsControllerCompat bars = barsOf(ShadowDialog.getLatestDialog());
        assertFalse(bars.isAppearanceLightStatusBars());
        assertFalse(bars.isAppearanceLightNavigationBars());
    }

    @Test
    public void aLongPressedPhotoIsLiftedRatherThanOpened() {
        MessageActivity activity = open(/* isDefault= */ true);
        Text photo = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123")
                .attach(new ImageAttachment(Uri.parse("content://media/external/images/media/1")))
                .build();
        View row = LayoutInflater.from(activity).inflate(R.layout.right_attachment_single, null, false);
        Pressed pressed = new Pressed();
        MessageAdapter.AttachmentViewHolder holder = new MessageAdapter.AttachmentViewHolder(row, pressed);
        holder.setMessage(activity, photo, false);
        View image = row.findViewById(R.id.image);

        assertTrue(image.performLongClick());

        assertEquals(Collections.singletonList(image), pressed.lifted);
        assertEquals(0, pressed.opened);
    }

    @Test
    public void aLongPressLeavesNoPressedRowBehindTheLift() {
        MessageActivity activity = open(/* isDefault= */ true);
        View row = LayoutInflater.from(activity).inflate(R.layout.right_single, null, false);
        MessageAdapter.MessageViewHolder holder = new MessageAdapter.MessageViewHolder(row, new Pressed());
        holder.setMessage(activity, MESSAGE, false);
        row.setPressed(true);

        row.performLongClick();

        assertFalse(row.isPressed());
    }

    private static WindowInsetsControllerCompat barsOf(Dialog dialog) {
        return WindowCompat.getInsetsController(dialog.getWindow(), dialog.getWindow().getDecorView());
    }

    /** Records what a row asks of the conversation. */
    private static final class Pressed implements MessageAdapter.OnClickListener {
        // The views lifted by long-presses, in order.
        private final List<View> lifted = new ArrayList<>();
        // How many times an attachment was asked to open.
        private int opened;

        @Override
        public void onItemClicked(Text text) {}

        @Override
        public boolean onItemLongClicked(Text text, View view) {
            lifted.add(view);
            return true;
        }

        @Override
        public void onAttachmentClicked(Text text) {
            opened++;
        }

        @Override
        public void onShareClicked(Text text) {}
    }

    private MessageActivity open(boolean isDefault) {
        if (isDefault) roles().addHeldRole(RoleManager.ROLE_SMS);
        Intent open = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, MESSAGE));
        controller = Robolectric.buildActivity(MessageActivity.class, open).setup();
        idle();
        return controller.get();
    }

    /** A stand-in for a message's bubble, placed in the conversation's window and laid out. */
    private static View bubble(MessageActivity activity, int gravity) {
        TextView bubble = new TextView(activity);
        bubble.setText(MESSAGE.getBody());
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(600, 160, gravity);
        params.setMargins(48, 100, 48, 16);
        ((ViewGroup) activity.findViewById(android.R.id.content)).addView(bubble, params);
        idle();
        return bubble;
    }

    private static int[] onScreen(View view) {
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return location;
    }

    private ShadowRoleManager roles() {
        return Shadow.extract(context.getSystemService(RoleManager.class));
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** The SMS and MMS providers, holding no messages, recording what the app deletes. */
    private static final class Messages extends ContentProvider {
        // Where each delete is recorded, owned by the test.
        private final List<Uri> deleted;

        Messages(List<Uri> deleted) {
            this.deleted = deleted;
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            return new MatrixCursor(projection == null ? new String[] {"_id"} : projection);
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            return 0;
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            deleted.add(uri);
            return 1;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }
    }
}
