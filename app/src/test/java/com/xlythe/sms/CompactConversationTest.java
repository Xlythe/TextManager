package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.xlythe.sms.util.ColorUtils;
import com.xlythe.swap.SwapEditText;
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
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

/**
 * A conversation in a window under 480dp tall, such as a phone on its side: a one-row composer whose
 * + swaps the field for the attachments, a bar that gives way to a name pill while a panel is open,
 * and a screen that reaches past a camera cutout.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class}, qualifiers = "w891dp-h411dp-land")
public class CompactConversationTest {
    // The status bar's height, in pixels.
    private static final int STATUS_BAR = 63;
    // The camera cutout's width at the side of a phone on its side, in pixels.
    private static final int CUTOUT = 110;
    // The gesture handle's height, in pixels.
    private static final int GESTURE_HANDLE = 48;

    // The application the activity runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    // The conversation the test opened, or null. It's closed after each test, because a conversation
    // left on screen keeps its notifications from posting in the tests that follow.
    private ActivityController<MessageActivity> controller;

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS);
        Shadows.shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            MessageActivityTest.NoConversations provider = new MessageActivityTest.NoConversations(new ArrayList<>());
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
    public void windowsUnder480dpTallAreCompact() {
        Configuration configuration = new Configuration();
        configuration.screenHeightDp = 479;
        assertTrue(MessageActivity.isCompact(configuration));
        configuration.screenHeightDp = 480;
        assertFalse(MessageActivity.isCompact(configuration));
        configuration.screenHeightDp = Configuration.SCREEN_HEIGHT_DP_UNDEFINED;
        assertFalse(MessageActivity.isCompact(configuration));
    }

    @Test
    public void theCompactToolbarFitsTheTitleAtLargeFontScale() {
        float originalFontScale = RuntimeEnvironment.getFontScale();
        RuntimeEnvironment.setFontScale(2f);
        try {
            Toolbar toolbar = open().findViewById(R.id.toolbar);
            TextView title = toolbar.findViewById(R.id.conversation_name);
            assertNotNull(title);
            assertNotNull(title.getLayout());
            int requiredHeight = title.getLayout().getHeight()
                    + title.getCompoundPaddingTop() + title.getCompoundPaddingBottom();
            assertTrue("The title must have enough height for its full line",
                    title.getHeight() >= requiredHeight);
        } finally {
            RuntimeEnvironment.setFontScale(originalFontScale);
        }
    }

    /**
     * A taller window has the same one-row composer: + swaps the field for the attachments and
     * brings it back with its draft. With no name pill, the bar stays while a panel is open.
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp-port")
    public void aTallWindowSwapsTheFieldForTheAttachmentsToo() {
        MessageActivity activity = open();
        assertNull(activity.findViewById(R.id.name_pill));
        SwapEditText field = activity.findViewById(R.id.edit_text);
        field.setText("On my way");

        activity.findViewById(R.id.attach).performClick();
        settle();
        assertFalse(field.isShown());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.attachments).getVisibility());
        assertFalse(activity.findViewById(R.id.composer_action).isShown());

        activity.findViewById(R.id.attach).performClick();
        settle();
        assertTrue(field.isShown());
        assertEquals(View.GONE, activity.findViewById(R.id.attachments).getVisibility());
        assertEquals("On my way", String.valueOf(field.getText()));

        activity.findViewById(R.id.sticker).performClick();
        settle();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.toolbar).getVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.attachments).getVisibility());
    }

    @Test
    public void theComposerIsOneRowOfPlusFieldAndVoice() {
        MessageActivity activity = open();
        View plus = activity.findViewById(R.id.attach);
        View field = activity.findViewById(R.id.edit_text);
        View send = activity.findViewById(R.id.composer_action);

        assertTrue(field.isShown());
        assertEquals(View.GONE, activity.findViewById(R.id.attachments).getVisibility());
        assertTrue(rightOf(plus) <= leftOf(field));
        assertTrue(rightOf(field) <= leftOf(send));
        int row = activity.findViewById(R.id.composer_row).getHeight();
        assertEquals(row, activity.findViewById(R.id.text_composer).getHeight());
        assertTrue(row >= dp(52) && row < dp(52) * 2);
    }

    @Test
    @Config(qualifiers = "+ar")
    public void rightToLeftPutsPlusAtTheRight() {
        MessageActivity activity = open();

        assertTrue(leftOf(activity.findViewById(R.id.attach)) >= rightOf(activity.findViewById(R.id.edit_text)));
        assertTrue(leftOf(activity.findViewById(R.id.edit_text)) >= rightOf(activity.findViewById(R.id.composer_action)));
    }

    @Test
    public void plusSwapsTheFieldForTheAttachmentsAndBack() {
        MessageActivity activity = open();
        View plus = activity.findViewById(R.id.attach);

        plus.performClick();
        settle();
        assertFalse(activity.findViewById(R.id.edit_text).isShown());
        assertFalse(activity.findViewById(R.id.composer_action).isShown());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.attachments).getVisibility());
        for (int id : new int[] {R.id.gallery, R.id.camera_button, R.id.sticker, R.id.mic}) {
            assertTrue(activity.findViewById(id).getWidth() >= dp(48));
        }
        assertEquals(45f, plus.getRotation(), 0.01f);
        assertEquals(context.getString(R.string.attach_close), plus.getContentDescription());

        plus.performClick();
        settle();
        assertTrue(activity.findViewById(R.id.edit_text).isShown());
        assertTrue(activity.findViewById(R.id.voice_shortcut).isShown());
        assertEquals(View.GONE, activity.findViewById(R.id.attachments).getVisibility());
        assertEquals(0f, plus.getRotation(), 0.01f);
        assertEquals(context.getString(R.string.attach), plus.getContentDescription());
    }

    @Test
    public void backBringsTheFieldBackBeforeLeaving() {
        MessageActivity activity = open();
        assertFalse(activity.getOnBackPressedDispatcher().hasEnabledCallbacks());
        activity.findViewById(R.id.attach).performClick();
        settle();
        assertTrue(activity.getOnBackPressedDispatcher().hasEnabledCallbacks());

        activity.getOnBackPressedDispatcher().onBackPressed();
        settle();

        assertTrue(activity.findViewById(R.id.edit_text).isShown());
        assertFalse(activity.isFinishing());
        assertFalse(activity.getOnBackPressedDispatcher().hasEnabledCallbacks());
        activity.getOnBackPressedDispatcher().onBackPressed();
        assertTrue(activity.isFinishing());
    }

    @Test
    public void aPanelPutsTheNamePillInTheBarsPlaceUntilItCloses() {
        MessageActivity activity = open();
        Toolbar toolbar = activity.findViewById(R.id.toolbar);
        TextView pill = activity.findViewById(R.id.name_pill);
        View transcript = activity.findViewById(R.id.list);
        SwapEditText editor = composer(activity);
        String draft = "First line\nSecond line\nThird line";
        editor.setText(draft);
        assertEquals(3, editor.getMaxLines());
        assertEquals(View.VISIBLE, toolbar.getVisibility());
        assertEquals(View.GONE, pill.getVisibility());

        activity.findViewById(R.id.attach).performClick();
        activity.findViewById(R.id.sticker).performClick();
        settle();
        assertTrue(composer(activity).getFragmentVisibility());
        assertEquals(View.GONE, toolbar.getVisibility());
        assertEquals(View.VISIBLE, pill.getVisibility());
        assertTrue("The name pill must leave the list unobstructed", bottomOf(pill) <= topOf(transcript));
        assertEquals(2, editor.getMaxLines());
        assertEquals(draft, editor.getText().toString());
        TextView title = activity.findViewById(R.id.conversation_name);
        assertEquals(title.getText().toString(), pill.getText().toString());

        // Tapping the pill brings the bar back while the panel stays.
        pill.performClick();
        settle();
        assertEquals(View.VISIBLE, toolbar.getVisibility());
        assertEquals(View.GONE, pill.getVisibility());
        assertTrue(composer(activity).getFragmentVisibility());

        // Closing the panel leaves the bar, and the next panel hides it again.
        activity.getOnBackPressedDispatcher().onBackPressed();
        settle();
        assertFalse(composer(activity).getFragmentVisibility());
        assertEquals(View.VISIBLE, toolbar.getVisibility());
        assertEquals(3, editor.getMaxLines());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.attachments).getVisibility());
        activity.findViewById(R.id.gallery).performClick();
        settle();
        assertEquals(View.GONE, toolbar.getVisibility());
        assertEquals(View.VISIBLE, pill.getVisibility());
    }

    @Test
    public void openingAPanelShowsTheAttachmentsBesideIt() {
        // A panel can open without +, as one restored after a recreation does.
        MessageActivity activity = open();

        activity.findViewById(R.id.sticker).performClick();
        settle();

        assertTrue(composer(activity).getFragmentVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.attachments).getVisibility());
        assertFalse(activity.findViewById(R.id.edit_text).isShown());
    }

    @Test
    public void aTallPanelAtLargeTextLeavesRoomForTheTranscript() {
        float originalFontScale = RuntimeEnvironment.getFontScale();
        RuntimeEnvironment.setFontScale(2f);
        try {
            MessageActivity activity = open();
            activity.findViewById(R.id.attach).performClick();
            activity.findViewById(R.id.sticker).performClick();
            settle();
            View transcript = activity.findViewById(R.id.list);
            View pill = activity.findViewById(R.id.name_pill);
            View panel = activity.findViewById(R.id.container);
            assertEquals(View.VISIBLE, pill.getVisibility());

            // Match a panel that remembers a tall keyboard, leaving just 40 dp before adaptation.
            ViewGroup.LayoutParams params = panel.getLayoutParams();
            params.height = panel.getHeight() + transcript.getHeight() - dp(40);
            panel.setLayoutParams(params);
            settle();

            assertTrue(composer(activity).getFragmentVisibility());
            assertEquals(View.GONE, pill.getVisibility());
            assertTrue(transcript.getHeight() >= activity.getResources()
                    .getDimensionPixelSize(R.dimen.compact_min_transcript_height));
        } finally {
            RuntimeEnvironment.setFontScale(originalFontScale);
        }
    }

    @Test
    public void theStickerManagersPackRowTakesTheWholeRowsPlace() {
        // Its row leads with a back arrow, so + would only stand beside an empty slot.
        MessageActivity activity = open();
        activity.findViewById(R.id.attach).performClick();
        activity.findViewById(R.id.sticker).performClick();
        settle();

        activity.setAttachmentRowHidden(true);
        settle();
        assertEquals(View.GONE, activity.findViewById(R.id.composer_row).getVisibility());

        activity.closeStickers();
        settle();
        assertFalse(composer(activity).getFragmentVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.composer_row).getVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.attachments).getVisibility());
        assertFalse(activity.findViewById(R.id.edit_text).isShown());
    }

    @Test
    public void theAttachmentsStayInTheFieldsPlaceThroughARecreation() {
        // A dark theme switch or a split screen resize recreates the conversation.
        open().findViewById(R.id.attach).performClick();
        settle();

        controller.recreate();
        settle();

        MessageActivity activity = controller.get();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.attachments).getVisibility());
        assertFalse(activity.findViewById(R.id.edit_text).isShown());
        assertEquals(45f, activity.findViewById(R.id.attach).getRotation(), 0.01f);
    }

    @Test
    @Config(minSdk = 30, qualifiers = "w580dp-h360dp-land")
    public void theBarListAndComposerReachPastACutoutWithTheirContentClearOfIt() {
        // From Android 15 the window reaches under the status bar, the gesture handle and the cutout.
        MessageActivity activity = open();
        ViewCompat.dispatchApplyWindowInsets(activity.findViewById(android.R.id.content), new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(CUTOUT, 0, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, GESTURE_HANDLE))
                .build());
        settle();

        View statusBar = activity.findViewById(R.id.status_bar_space);
        assertEquals(STATUS_BAR, statusBar.getHeight());
        assertEquals(ColorUtils.getDarkColor(42), ((ColorDrawable) statusBar.getBackground()).getColor());
        int windowHeight = activity.getWindow().getDecorView().getHeight();
        for (int id : new int[] {R.id.toolbar, R.id.list, R.id.text_composer}) {
            View view = activity.findViewById(id);
            assertEquals(0, leftOf(view));
            assertEquals(CUTOUT, view.getPaddingLeft());
        }
        assertEquals(STATUS_BAR, topOf(activity.findViewById(R.id.toolbar)));
        View composer = activity.findViewById(R.id.text_composer);
        assertEquals(GESTURE_HANDLE, composer.getPaddingBottom());
        assertEquals(windowHeight, bottomOf(composer));
        assertTrue(leftOf(activity.findViewById(R.id.attach)) >= CUTOUT);
    }

    /** Opens conversation 42 in the test's window, laid out. */
    private MessageActivity open() {
        Text latest = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Intent open = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(42, latest));
        controller = Robolectric.buildActivity(MessageActivity.class, open).setup();
        settle();
        return controller.get();
    }

    /** Lets transitions, animations and layout passes finish. */
    private static void settle() {
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
    }

    private static SwapEditText composer(MessageActivity activity) {
        return activity.findViewById(R.id.edit_text);
    }

    private int dp(int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    private static int leftOf(View view) {
        int[] location = new int[2];
        view.getLocationInWindow(location);
        return location[0];
    }

    private static int rightOf(View view) {
        return leftOf(view) + view.getWidth();
    }

    private static int topOf(View view) {
        int[] location = new int[2];
        view.getLocationInWindow(location);
        return location[1];
    }

    private static int bottomOf(View view) {
        return topOf(view) + view.getHeight();
    }
}
