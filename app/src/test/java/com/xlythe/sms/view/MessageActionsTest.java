package com.xlythe.sms.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Activity;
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
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.provider.Telephony;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.graphics.drawable.BitmapDrawable;
import android.view.LayoutInflater;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.MessageActivity;
import com.xlythe.sms.R;
import com.xlythe.sms.ShadowCachingShortcutManager;
import com.xlythe.sms.adapter.MessageAdapter;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.TestThreads;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.VideoAttachment;
import com.xlythe.textmanager.text.VoiceAttachment;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowRoleManager;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
    static {
        ReflectionHelpers.setField(MESSAGE, "mId", 7L);
    }

    // A photo the tests send.
    private static final Uri PHOTO = Uri.parse("content://media/external/images/media/1");

    // A photo sent on its own, with no text.
    private static final Text PHOTO_ONLY = new Text.DebugBuilder()
            .setThreadId(42).setSender("+16505550123").attach(new ImageAttachment(PHOTO)).build();

    // A photo sent with a caption.
    private static final Text CAPTIONED_PHOTO = new Text.DebugBuilder()
            .setThreadId(42).setSender("+16505550123").message("look at this")
            .attach(new ImageAttachment(PHOTO)).build();

    // Two photos sent with a caption, which show as a grid.
    private static final Text CAPTIONED_PHOTOS = new Text.DebugBuilder()
            .setThreadId(42).setSender("+16505550123").message("look at these")
            .attach(new ImageAttachment(PHOTO))
            .addAttachment(new ImageAttachment(Uri.parse("content://media/external/images/media/2"))).build();

    // A video sent on its own, with no text.
    private static final Text VIDEO_ONLY = new Text.DebugBuilder()
            .setThreadId(42).setSender("+16505550123")
            .attach(new VideoAttachment(Uri.parse("content://media/external/video/media/1"))).build();

    // The size of a video's bubble, in pixels, and the radius of its corners.
    private static final int VIDEO_SIZE = 400;
    private static final float VIDEO_CORNER = 48;

    // The application the activity runs in.
    private final Application context = RuntimeEnvironment.getApplication();

    // The messages the app deleted, as the URIs it asked the SMS provider to delete.
    private final List<Uri> deleted = new ArrayList<>();
    private final Messages provider = new Messages(deleted);

    // The conversation the test opened.
    private ActivityController<MessageActivity> controller;

    @Before
    public void setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS);
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        roles().addAvailableRole(RoleManager.ROLE_SMS);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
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
        View reactions = card.findViewById(R.id.message_actions_reactions);
        assertEquals(bubble.getWidth(), lifted.getWidth());
        assertEquals(bubble.getHeight(), lifted.getHeight());
        assertEquals(onScreen(bubble)[0], onScreen(lifted)[0]);
        assertEquals(View.VISIBLE, reactions.getVisibility());
        assertTrue(onScreen(reactions)[1] + reactions.getHeight() <= onScreen(lifted)[1]);
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_copy).getVisibility());
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_details).getVisibility());
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_delete).getVisibility());
        View actions = card.findViewById(R.id.message_actions_card);
        assertTrue("The card is under the message", onScreen(actions)[1] >= onScreen(lifted)[1] + lifted.getHeight());
        assertEquals("A sent message's card lines up with its end",
                onScreen(lifted)[0] + lifted.getWidth(), onScreen(actions)[0] + actions.getWidth());
    }

    @Test
    public void aTextOffersCopyAndDeleteButNotShare() {
        MessageActivity activity = open(/* isDefault= */ true);

        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();

        Dialog card = ShadowDialog.getLatestDialog();
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_copy).getVisibility());
        assertEquals(View.GONE, card.findViewById(R.id.action_share).getVisibility());
        assertEquals(View.GONE, card.findViewById(R.id.action_save).getVisibility());
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_delete).getVisibility());
    }

    @Test
    public void aPhotoWithNoTextOffersShareAndDeleteButNotCopy() {
        MessageActivity activity = open(/* isDefault= */ true);

        activity.onItemLongClicked(PHOTO_ONLY, bubble(activity, Gravity.TOP | Gravity.END));
        idle();

        Dialog card = ShadowDialog.getLatestDialog();
        assertEquals(View.GONE, card.findViewById(R.id.action_copy).getVisibility());
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_share).getVisibility());
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_delete).getVisibility());
    }

    @Test
    public void aCaptionedPhotoOffersCopyShareAndDelete() {
        MessageActivity activity = open(/* isDefault= */ true);

        activity.onItemLongClicked(CAPTIONED_PHOTO, bubble(activity, Gravity.TOP | Gravity.END));
        idle();

        Dialog card = ShadowDialog.getLatestDialog();
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_copy).getVisibility());
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_share).getVisibility());
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_delete).getVisibility());
    }

    @Test
    public void shareSendsThePhotoToTheShareSheet() {
        MessageActivity activity = open(/* isDefault= */ true);
        activity.onItemLongClicked(PHOTO_ONLY, bubble(activity, Gravity.TOP | Gravity.END));
        idle();
        Dialog card = ShadowDialog.getLatestDialog();

        card.findViewById(R.id.action_share).performClick();
        idle();

        assertFalse(card.isShowing());
        Intent chooser = shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        Intent share = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals(Intent.ACTION_SEND, share.getAction());
        assertEquals(PHOTO, share.getParcelableExtra(Intent.EXTRA_STREAM));
    }

    @Test
    public void aVoiceNoteCanBeSavedWithoutTheDefaultSmsRole() {
        MessageActivity activity = open(/* isDefault= */ false);
        Text voiceNote = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123")
                .attach(new VoiceAttachment(Uri.parse("content://mms/part/7"))).build();

        assertTrue(activity.onItemLongClicked(voiceNote, bubble(activity, Gravity.TOP | Gravity.END)));
        idle();
        Dialog card = ShadowDialog.getLatestDialog();
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_save).getVisibility());
        card.findViewById(R.id.action_save).performClick();
        idle();
        Intent create = shadowOf(activity).getNextStartedActivityForResult().intent;
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, create.getAction());
        assertEquals("audio/amr", create.getType());
    }

    @Test
    public void aReadOnlyVoiceNoteStillOffersItsDetails() {
        MessageActivity activity = open(/* isDefault= */ false);
        Text voiceNote = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123")
                .attach(new VoiceAttachment(Uri.EMPTY)).build();

        assertTrue(activity.onItemLongClicked(voiceNote, bubble(activity, Gravity.TOP | Gravity.END)));
        idle();

        Dialog card = ShadowDialog.getLatestDialog();
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_details).getVisibility());
        assertEquals(View.GONE, card.findViewById(R.id.action_save).getVisibility());
        assertEquals(View.GONE, card.findViewById(R.id.message_actions_reactions).getVisibility());
    }

    @Test
    public void aPhotoAndItsCaptionLiftTogether() {
        MessageActivity activity = open(/* isDefault= */ true);
        View photo = bubble(activity, Gravity.TOP | Gravity.END);
        View caption = bubble(activity, Gravity.TOP | Gravity.END);
        caption.setTranslationY(200);
        caption.getLayoutParams().width = photo.getWidth() * 3 / 4;
        caption.requestLayout();
        idle();

        activity.onItemLongClicked(CAPTIONED_PHOTO, photo, caption);
        idle();

        View lifted = ShadowDialog.getLatestDialog().findViewById(R.id.message_actions_lifted);
        assertEquals(onScreen(photo)[0], onScreen(lifted)[0]);
        assertEquals(photo.getWidth(), lifted.getWidth());
        assertEquals(onScreen(caption)[1] + caption.getHeight() - onScreen(photo)[1], lifted.getHeight());
    }

    @Test
    public void aMessageNearTheBottomMovesUpWithItsActionsBelow() {
        MessageActivity activity = open(/* isDefault= */ true);
        View bubble = bubble(activity, Gravity.BOTTOM | Gravity.END);

        activity.onItemLongClicked(MESSAGE, bubble);
        idle();

        Dialog card = ShadowDialog.getLatestDialog();
        View lifted = card.findViewById(R.id.message_actions_lifted);
        View actions = card.findViewById(R.id.message_actions_card);
        assertTrue(onScreen(lifted)[1] < onScreen(bubble)[1]);
        assertTrue(onScreen(lifted)[1] + lifted.getHeight() <= onScreen(actions)[1]);
        View root = card.findViewById(R.id.message_actions);
        assertTrue(onScreen(actions)[1] + actions.getHeight() < onScreen(root)[1] + root.getHeight());
    }

    @Test
    public void onlyTheDefaultSmsAppOffersDelete() {
        MessageActivity activity = open(/* isDefault= */ false);

        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();

        Dialog card = ShadowDialog.getLatestDialog();
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_copy).getVisibility());
        assertEquals(View.GONE, card.findViewById(R.id.action_delete).getVisibility());
        assertEquals(View.GONE, card.findViewById(R.id.message_actions_reactions).getVisibility());
    }

    @Test
    public void aReactionTargetsTheSelectedMessageAndHasAReadableSmsFallback() {
        MessageActivity activity = open(/* isDefault= */ true);
        java.util.concurrent.atomic.AtomicReference<String> body = new java.util.concurrent.atomic.AtomicReference<>();
        Dialog card = MessageActions.show(activity,
                new View[] {bubble(activity, Gravity.TOP | Gravity.END)}, MESSAGE, true, null,
                new MessageActions.Listener() {
                    @Override
                    public void onCopy(Text text) {}

                    @Override
                    public void onShare(Text text) {}

                    @Override
                    public void onSave(Text text) {}

                    @Override
                    public void onDetails(Text text) {}

                    @Override
                    public void onDelete(Text text) {}

                    @Override
                    public void onReaction(Text text, MessageReaction reaction) {
                        body.set(reaction.smsBody(text));
                    }
                });
        assertNotNull(card);
        idle();
        ViewGroup choices = card.findViewById(R.id.message_reaction_choices);
        assertTrue(choices.getChildAt(6).performClick());
        assertTrue(card.isShowing());
        assertEquals("👎", ((android.widget.TextView) choices.getChildAt(0)).getText().toString());
        assertTrue(choices.getChildAt(6).performClick());
        assertTrue(choices.getChildAt(0).performClick());
        assertFalse(card.isShowing());
        assertEquals("Loved “" + MESSAGE.getBody() + "”", body.get());
        assertEquals("Liked an image", MessageReaction.LIKE.smsBody(PHOTO_ONLY));
        assertEquals("Reacted 😮 to “" + MESSAGE.getBody() + "”", MessageReaction.SURPRISE.smsBody(MESSAGE));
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
        View list = activity.findViewById(R.id.list);
        int effect = Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY;
        assertEquals(effect, shadowOf(list).lastHapticFeedbackPerformed());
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
    public void detailsSayWhoAMessageCameFromAndWhen() {
        Text received = new Text.DebugBuilder()
                .setThreadId(42).setSender("+16505550123").message("see you at noon").build();
        ReflectionHelpers.setField(received, "mIncoming", true);
        ReflectionHelpers.setField(received, "mDate", 1765195200000L);
        MessageActivity activity = open(/* isDefault= */ true);
        activity.onItemLongClicked(received, bubble(activity, Gravity.TOP | Gravity.START));
        idle();
        Dialog card = ShadowDialog.getLatestDialog();

        card.findViewById(R.id.action_details).performClick();
        idle();

        assertFalse(card.isShowing());
        Dialog details = ShadowDialog.getLatestDialog();
        assertTrue(details.isShowing());
        assertEquals(activity.getString(R.string.message_details_sms), value(details, R.id.message_details_type));
        assertEquals(activity.getString(R.string.message_details_from), label(details, R.id.message_details_people));
        assertEquals("16505550123", digits(value(details, R.id.message_details_people)));
        assertEquals(activity.getString(R.string.message_details_received), label(details, R.id.message_details_time));
        assertEquals(DateUtils.formatDateTime(activity, 1765195200000L,
                        DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_SHOW_TIME),
                value(details, R.id.message_details_time));
        assertNull("Only a sent message has a status", details.findViewById(R.id.message_details_status));
    }

    @Test
    public void detailsOfAMessageThatFailedSayItWasntSent() {
        Text failed = new Text.DebugBuilder()
                .setThreadId(42).addRecipient("+16505550199").message("running late").build();
        ReflectionHelpers.setField(failed, "mStatus", Telephony.TextBasedSmsColumns.STATUS_FAILED);
        MessageActivity activity = open(/* isDefault= */ true);
        activity.onItemLongClicked(failed, bubble(activity, Gravity.TOP | Gravity.END));
        idle();

        ShadowDialog.getLatestDialog().findViewById(R.id.action_details).performClick();
        idle();

        Dialog details = ShadowDialog.getLatestDialog();
        assertEquals(activity.getString(R.string.message_details_to), label(details, R.id.message_details_people));
        assertEquals("16505550199", digits(value(details, R.id.message_details_people)));
        assertEquals(activity.getString(R.string.message_details_sent), label(details, R.id.message_details_time));
        assertEquals(activity.getString(R.string.message_details_not_sent), value(details, R.id.message_details_status));
    }

    @Test
    public void aSentMessageSaysHowFarItGot() {
        Text sent = new Text.DebugBuilder().setThreadId(42).addRecipient("+16505550199").message("hi").build();
        ReflectionHelpers.setField(sent, "mStatus", Telephony.TextBasedSmsColumns.STATUS_NONE);
        assertEquals(R.string.message_details_sent_status, MessageDetails.status(sent));
        ReflectionHelpers.setField(sent, "mStatus", Telephony.TextBasedSmsColumns.STATUS_COMPLETE);
        assertEquals(R.string.message_details_delivered, MessageDetails.status(sent));
        ReflectionHelpers.setField(sent, "mStatus", Telephony.TextBasedSmsColumns.STATUS_PENDING);
        ReflectionHelpers.setField(sent, "mDate", System.currentTimeMillis());
        assertEquals(R.string.message_details_sending, MessageDetails.status(sent));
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
    public void deletionRefreshesTheConversationEvenWhenTheProviderSendsNoNotification() {
        provider.hasMessage = true;
        MessageActivity activity = open(/* isDefault= */ true);
        RecyclerView list = activity.findViewById(R.id.list);
        assertEquals(1, list.getAdapter().getItemCount());

        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();
        ShadowDialog.getLatestDialog().findViewById(R.id.action_delete).performClick();
        idle();

        assertEquals(0, list.getAdapter().getItemCount());
        assertEquals(Activity.RESULT_OK, shadowOf(activity).getResultCode());
    }

    @Test
    public void aRefusedDeleteKeepsTheMessageAndShowsFeedback() {
        provider.hasMessage = true;
        provider.rejectDeletes = true;
        MessageActivity activity = open(/* isDefault= */ true);

        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();
        ShadowDialog.getLatestDialog().findViewById(R.id.action_delete).performClick();
        idle();

        RecyclerView list = activity.findViewById(R.id.list);
        assertEquals(1, list.getAdapter().getItemCount());
        assertTrue(provider.hasMessage);
        TextView snackbar = activity.getWindow().getDecorView()
                .findViewById(com.google.android.material.R.id.snackbar_text);
        assertNotNull(snackbar);
        assertEquals(activity.getString(R.string.message_delete_failed), snackbar.getText().toString());
    }

    @Test
    @Config(minSdk = 30, shadows = ShadowCachingShortcutManager.class)
    public void deletingAConversationsLastMessageRemovesItsShortcut() {
        MessageActivity activity = open(/* isDefault= */ true);
        // Long-lived, as ShortcutUtils makes a conversation's shortcut.
        ShortcutManagerCompat.pushDynamicShortcut(activity, new ShortcutInfoCompat.Builder(activity, MESSAGE.getThreadId())
                .setShortLabel("+16505550123")
                .setIntent(new Intent(Intent.ACTION_VIEW))
                .setLongLived(true)
                .build());
        assertTrue("the conversation has no shortcut to remove", hasShortcut(MESSAGE.getThreadId()));
        activity.onItemLongClicked(MESSAGE, bubble(activity, Gravity.TOP | Gravity.END));
        idle();

        // The provider has no other messages, so the conversation is empty once this one goes.
        ShadowDialog.getLatestDialog().findViewById(R.id.action_delete).performClick();
        idle();

        assertFalse("the system still holds the emptied conversation's shortcut", hasShortcut(MESSAGE.getThreadId()));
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
        View row = LayoutInflater.from(activity).inflate(R.layout.right_attachment_single, null, false);
        Pressed pressed = new Pressed();
        MessageAdapter.AttachmentViewHolder holder = new MessageAdapter.AttachmentViewHolder(row, pressed);
        holder.setMessage(activity, PHOTO_ONLY, false);
        View image = row.findViewById(R.id.image);

        assertTrue(image.performLongClick());

        assertEquals(Collections.singletonList(Collections.singletonList(image)), pressed.lifted);
        assertEquals(0, pressed.opened);
    }

    @Test
    public void aLongPressedPhotoLiftsWithItsCaption() {
        MessageActivity activity = open(/* isDefault= */ true);
        View row = LayoutInflater.from(activity).inflate(R.layout.right_attachment_single, null, false);
        Pressed pressed = new Pressed();
        MessageAdapter.AttachmentViewHolder holder = new MessageAdapter.AttachmentViewHolder(row, pressed);
        holder.setMessage(activity, CAPTIONED_PHOTO, false);

        assertTrue(row.findViewById(R.id.image).performLongClick());

        assertEquals(Collections.singletonList(Arrays.asList(row.findViewById(R.id.image), row.findViewById(R.id.frame))),
                pressed.lifted);
    }

    @Test
    public void aLongPressedPhotoGridLiftsWithItsCaption() {
        MessageActivity activity = open(/* isDefault= */ true);
        View row = LayoutInflater.from(activity).inflate(R.layout.right_attachment_single, null, false);
        Pressed pressed = new Pressed();
        MessageAdapter.AttachmentViewHolder holder = new MessageAdapter.AttachmentViewHolder(row, pressed);
        holder.setMessage(activity, CAPTIONED_PHOTOS, false);
        ViewGroup grid = row.findViewById(R.id.photo_grid);
        assertEquals(View.VISIBLE, grid.getVisibility());

        assertTrue(grid.getChildAt(1).performLongClick());

        assertEquals(Collections.singletonList(Arrays.asList(grid, row.findViewById(R.id.frame))), pressed.lifted);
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
        assertEquals(HapticFeedbackConstants.LONG_PRESS, shadowOf(row).lastHapticFeedbackPerformed());
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void aVideoLiftsWithThePictureTheScreenShowsAndItsRoundedCorners() {
        MessageActivity activity = open(/* isDefault= */ true);
        TextureView video = new Video(activity, Color.RED);
        View bubble = videoBubble(activity, video);
        // Drawn off screen, a video's bubble is blank; on screen it shows the picture, green here.
        Bitmap screen = solid(VIDEO_SIZE, VIDEO_SIZE, Color.GREEN);

        Bitmap lifted = MessageActions.compose(new View[] {bubble}, boundsOf(bubble), blank(),
                screen, Collections.singletonList(video), new HashMap<>());

        assertEquals(Color.GREEN, lifted.getPixel(VIDEO_SIZE / 2, VIDEO_SIZE / 2));
        assertEquals(Color.GREEN, lifted.getPixel(VIDEO_SIZE / 2, 2));
        assertEquals("The corners stay round", 0, Color.alpha(lifted.getPixel(2, 2)));
        assertEquals(0, Color.alpha(lifted.getPixel(VIDEO_SIZE - 3, VIDEO_SIZE - 3)));
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void withoutTheScreenAVideoLiftsWithItsOwnPicture() {
        MessageActivity activity = open(/* isDefault= */ true);
        TextureView video = new Video(activity, Color.RED);
        View bubble = videoBubble(activity, video);
        Map<View, Bitmap> pictures = new HashMap<>();
        pictures.put(video, video.getBitmap());

        Bitmap lifted = MessageActions.compose(new View[] {bubble}, boundsOf(bubble), blank(),
                /* screen= */ null, Collections.singletonList(video), pictures);

        assertEquals(Color.RED, lifted.getPixel(VIDEO_SIZE / 2, VIDEO_SIZE / 2));
        assertEquals("The corners stay round", 0, Color.alpha(lifted.getPixel(2, 2)));
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void aSurfaceViewsPictureShowsThroughTheWindowUnderWhatIsDrawnOverIt() {
        MessageActivity activity = open(/* isDefault= */ true);
        SurfaceView video = new SurfaceView(activity);
        View bubble = videoBubble(activity, video);
        // The window has a clear hole where the surface shows, with a play button drawn over it.
        Bitmap screen = Bitmap.createBitmap(VIDEO_SIZE, VIDEO_SIZE, Bitmap.Config.ARGB_8888);
        Paint white = new Paint();
        white.setColor(Color.WHITE);
        new Canvas(screen).drawRect(180, 180, 220, 220, white);
        Map<View, Bitmap> pictures = new HashMap<>();
        pictures.put(video, solid(VIDEO_SIZE, VIDEO_SIZE, Color.BLUE));

        Bitmap lifted = MessageActions.compose(new View[] {bubble}, boundsOf(bubble), blank(),
                screen, Collections.singletonList(video), pictures);

        assertEquals(Color.WHITE, lifted.getPixel(VIDEO_SIZE / 2, VIDEO_SIZE / 2));
        assertEquals(Color.BLUE, lifted.getPixel(100, 100));
        assertEquals("The corners stay round", 0, Color.alpha(lifted.getPixel(2, 2)));
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w480dp-h891dp")
    public void aLongPressedVideoLiftsOnceItsPictureIsCopied() {
        MessageActivity activity = open(/* isDefault= */ true);
        View bubble = videoBubble(activity, new Video(activity, Color.RED));

        assertTrue(activity.onItemLongClicked(VIDEO_ONLY, bubble));
        idle();

        Dialog card = ShadowDialog.getLatestDialog();
        assertNotNull(card);
        assertTrue(card.isShowing());
        ImageView lifted = card.findViewById(R.id.message_actions_lifted);
        Bitmap picture = ((BitmapDrawable) lifted.getDrawable()).getBitmap();
        assertEquals(VIDEO_SIZE, picture.getWidth());
        assertEquals("The video isn't blank", 255, Color.alpha(picture.getPixel(VIDEO_SIZE / 2, VIDEO_SIZE / 2)));
        assertEquals("The corners stay round", 0, Color.alpha(picture.getPixel(2, 2)));
        assertEquals(View.VISIBLE, card.findViewById(R.id.action_share).getVisibility());
        assertEquals(View.GONE, card.findViewById(R.id.action_copy).getVisibility());
    }

    /** A video's picture on a TextureView, in one colour, as if it were playing. */
    private static final class Video extends TextureView {
        // The colour of every frame.
        private final int color;

        Video(android.content.Context context, int color) {
            super(context);
            this.color = color;
        }

        @Override
        public Bitmap getBitmap() {
            return solid(getWidth(), getHeight(), color);
        }
    }

    /** A stand-in for a video's bubble: the video in a frame clipped to rounded corners. */
    private static View videoBubble(MessageActivity activity, View video) {
        FrameLayout bubble = new FrameLayout(activity);
        bubble.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), VIDEO_CORNER);
            }
        });
        bubble.setClipToOutline(true);
        bubble.addView(video, new FrameLayout.LayoutParams(VIDEO_SIZE, VIDEO_SIZE));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(VIDEO_SIZE, VIDEO_SIZE, Gravity.TOP | Gravity.END);
        params.setMargins(48, 100, 48, 16);
        ((ViewGroup) activity.findViewById(android.R.id.content)).addView(bubble, params);
        idle();
        return bubble;
    }

    private static Rect boundsOf(View view) {
        int[] at = onScreen(view);
        return new Rect(at[0], at[1], at[0] + view.getWidth(), at[1] + view.getHeight());
    }

    /** What a video's bubble draws off screen: nothing. */
    /** Whether the system holds a shortcut with this id, as a dynamic shortcut or a cached one. */
    private boolean hasShortcut(String id) {
        for (ShortcutInfoCompat shortcut : ShortcutManagerCompat.getShortcuts(context,
                ShortcutManagerCompat.FLAG_MATCH_DYNAMIC | ShortcutManagerCompat.FLAG_MATCH_CACHED)) {
            if (id.equals(shortcut.getId())) {
                return true;
            }
        }
        return false;
    }

    private static Bitmap blank() {
        return Bitmap.createBitmap(VIDEO_SIZE, VIDEO_SIZE, Bitmap.Config.ARGB_8888);
    }

    private static Bitmap solid(int width, int height, int color) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        return bitmap;
    }

    private static WindowInsetsControllerCompat barsOf(Dialog dialog) {
        return WindowCompat.getInsetsController(dialog.getWindow(), dialog.getWindow().getDecorView());
    }

    /** Records what a row asks of the conversation. */
    private static final class Pressed implements MessageAdapter.OnClickListener {
        // The views each long-press lifted, in order.
        private final List<List<View>> lifted = new ArrayList<>();
        // How many times an attachment was asked to open.
        private int opened;

        @Override
        public void onItemClicked(Text text) {}

        @Override
        public boolean onItemLongClicked(Text text, View... views) {
            lifted.add(Arrays.asList(views));
            return true;
        }

        @Override
        public void onAttachmentClicked(Text text) {
            opened++;
        }

        @Override
        public void onAttachmentClicked(Text text, Attachment attachment) {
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
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(260, 160, gravity);
        params.setMargins(48, 100, 48, 16);
        ((ViewGroup) activity.findViewById(android.R.id.content)).addView(bubble, params);
        idle();
        return bubble;
    }

    private static String label(Dialog details, int row) {
        return ((TextView) details.findViewById(row).findViewById(R.id.message_detail_label)).getText().toString();
    }

    private static String value(Dialog details, int row) {
        return ((TextView) details.findViewById(row).findViewById(R.id.message_detail_value)).getText().toString();
    }

    /** The digits of a phone number, however it's formatted. */
    private static String digits(String number) {
        return number.replaceAll("[^0-9]", "");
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

    /** Telephony test data with a delete that does not send change notifications. */
    private static final class Messages extends ContentProvider {
        // Where each delete is recorded, owned by the test.
        private final List<Uri> deleted;
        boolean hasMessage;
        boolean rejectDeletes;

        Messages(List<Uri> deleted) {
            this.deleted = deleted;
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            MatrixCursor cursor = new MatrixCursor(projection == null ? new String[] {"_id"} : projection);
            if (hasMessage && Uri.parse("content://mms-sms/conversations/42").equals(uri)) {
                cursor.newRow().add("transport_type", "sms").add("_id", MESSAGE.getIdAsLong())
                        .add("thread_id", MESSAGE.getThreadIdAsLong()).add("date", MESSAGE.getTimestamp())
                        .add("address", "+16505550123").add("body", MESSAGE.getBody())
                        .add("type", android.provider.Telephony.Sms.MESSAGE_TYPE_SENT);
            }
            return cursor;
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
            if (rejectDeletes) return 0;
            deleted.add(uri);
            hasMessage = false;
            return 1;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }
    }
}
