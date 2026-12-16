package com.xlythe.sms;

import static android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID;

import com.xlythe.textmanager.text.VoiceAttachment;
import android.net.Uri;
import java.io.File;
import com.xlythe.sms.voice.VoiceNoteComposer;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.PorterDuff;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.telephony.PhoneNumberUtils;
import android.util.Log;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.Slide;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.view.Display;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.SubMenu;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.snackbar.Snackbar;
import com.xlythe.manager.notifications.messages.MessageBasedNotificationManager;
import com.xlythe.sms.adapter.MessageAdapter;
import com.xlythe.sms.drawable.ProfileDrawable;
import com.xlythe.sms.fragment.CameraFragment;
import com.xlythe.sms.fragment.GalleryFragment;
import com.xlythe.sms.fragment.StickerFragment;
import com.xlythe.sms.util.ColorUtils;
import com.xlythe.sms.util.CompactWindow;
import com.xlythe.sms.util.InteractionHaptics;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.sms.view.FoldObserver;
import com.xlythe.sms.view.MessagingPanes;
import com.xlythe.sms.view.TabletopConversation;
import com.xlythe.sms.view.MessageActions;
import com.xlythe.sms.view.MessageDetails;
import com.xlythe.sms.view.MessageReaction;
import com.xlythe.sms.view.PickerImeHandoff;
import com.xlythe.sms.view.SentBubbleMotion;
import com.xlythe.sms.view.SmartReplyStrip;
import com.xlythe.swap.SwapEditText;
import com.xlythe.textmanager.MessageObserver;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;
import com.xlythe.textmanager.text.util.MessageUtils;
import com.xlythe.textmanager.text.util.Utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

public class MessageActivity extends ThemedMessagingActivity
        implements MessageAdapter.OnClickListener, VoiceNoteComposer.Listener, StickerFragment.Host,
        CameraFragment.Host, GalleryFragment.FileBrowser {
    /** How long the attachment row takes to leave for the sticker manager's pack row, or come back. */
    private static final long ROW_SWAP_MS = 300;
    private static final Executor STAR_EDITS = Executors.newSingleThreadExecutor();

    private static final String TAG = TextManager.class.getSimpleName();
    // Debug logs include conversation contents, so they stay off in builds people use.
    private static final boolean DEBUG = false;

    /**
     * Windows shorter than this, in dp, get the compact conversation: a phone on its side, or a
     * short split screen.
     */
    @VisibleForTesting
    static final int COMPACT_HEIGHT_DP = 480;

    // The key for whether the composer shows the attachments in the field's place.
    private static final String KEY_ATTACHMENTS_SHOWN = "attachments_shown";
    private static final String KEY_JUMP_TO_LATEST_SHOWN = "jump_to_latest_shown";
    // The key for the photos waiting in the composer.
    private static final String KEY_TRAY = "tray";

    private int conversationColorPreset;
    private SendSimPicker mSendSim;
    private boolean mHadPhoneAccess;
    private ScheduledMessagePanel mScheduledMessages;
    private boolean mSchedulingDraft;

    public static final String EXTRA_THREAD = "thread";
    static final String EXTRA_SEARCH_MATCH = "search_match";
    /* ChooserTargetService cannot send Parcelables, so we make do with just the id */
    public static final String EXTRA_THREAD_ID = "thread_id";
    static final String EXTRA_INBOX_SCROLL = "inbox_scroll";

    private static Thread sActiveThread = null;

    public static boolean isVisible(String threadId) {
        if (sActiveThread != null) {
            return threadId.equals(sActiveThread.getId());
        }
        return false;
    }

    // The bar with the conversation's name.
    private Toolbar mToolbar;
    // The + that swaps the field for the attachments.
    private ImageView mAttachButton;
    // The attachment icons, which take the field's place while mAttachmentsShown.
    private View mAttachments;
    // In a short window, the conversation's name, shown in place of the bar while the keyboard or a
    // panel is open. Null in a taller one.
    @Nullable private TextView mNamePill;
    // The photos waiting in the composer to go with the next message.
    private ComposerTray mTray;
    private SmartReplyStrip mSmartReplies;
    @Nullable private String mReplyAnchor;
    private int mReplyRequest;
    private MediaAttachmentImport mMediaImport;
    private final ActivityResultLauncher<String[]> mOpenFiles = registerForActivityResult(
            new ActivityResultContracts.OpenMultipleDocuments(), this::importFiles);
    // True while the composer shows the attachments instead of the field.
    private boolean mAttachmentsShown;
    // True once the name pill was tapped to bring the bar back while typing. Cleared when the
    // keyboard and the panel close.
    private boolean mToolbarRequested;
    private boolean mCompactKeyboardOpen;
    private boolean mCompactPanelOpen;
    private boolean mCompactPillHidden;
    private boolean mCompactSingleLine;
    private boolean mCompactLatestAnchored;
    // Swap's attachment visibility can change when the keyboard or the field takes over.
    private final ViewTreeObserver.OnGlobalLayoutListener mComposerLayoutUpdater = () -> {
        updateComposerBack();
        updateCompactChrome();
    };
    private final OnBackPressedCallback mComposerBack = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            if (getSupportFragmentManager().findFragmentByTag("voice-note") != null) {
                getSupportFragmentManager().popBackStack();
            } else if (mEditText.getFragmentVisibility()) {
                mEditText.hideKeyboard();
            } else if (mAttachmentsShown) {
                setAttachmentsShown(false);
            } else {
                // A panel can close between the start and commit of Back.
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
            }
            updateComposerBack();
        }
    };
    private SwapEditText mEditText;
    private ImageView mSendButton;
    private View mComposerField;
    private View mComposerAction;
    private ImageView mVoiceShortcut;
    @Nullable private String mDialNumber;
    /**
     * True while the attachment row is hidden for the sticker manager's pack row. Kept here
     * because the row reports itself visible until its exit finishes.
     */
    private boolean mAttachmentRowHidden;
    private Thread mThread;
    @Nullable private ConversationInbox mConversationInbox;
    @Nullable private MessagingPanes mPanes;
    private TextManager mManager;
    private InboxOrganization mOrganization;
    private MessageTextList mRecyclerView;
    private View mJumpToLatest;
    private MessageAdapter mAdapter;
    private View mConversationTitle;
    private final ActivityResultLauncher<Intent> openDetails = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && mThread != null && mAdapter != null) {
                    refreshContactNames();
                    setResult(RESULT_OK);
                }
            });
    private AttachmentSaver mAttachmentSaver;
    @Nullable private SentBubbleMotion mSendMotion;
    @Nullable private PickerImeHandoff mPickerHandoff;
    private final MessageObserver mMessageObserver = new MessageObserver() {
        @Override
        public void notifyOutgoingMessageStored(String token, Uri row) {
            if (mSendMotion != null) mSendMotion.onStored(token, row);
        }

        @Override
        public void notifyDataChanged() {
            boolean followingLatest = isAtLatestMessage();
            Text.TextCursor updated = mManager.getMessageCursor(mThread);
            boolean incomingBelow = !followingLatest && updated.hasNewIncomingAtEnd(mAdapter.getCursor());
            mAdapter.swapCursor(updated);
            if (mSendSim != null) mSendSim.refreshService();
            refreshSmartReplies();
            invalidateOptionsMenu();
            // Messages that arrive while the conversation is in the background stay unread.
            if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
                mManager.markAsRead(mThread);
            }
            if (followingLatest || mAdapter.getItemCount() == 0) {
                jumpToLatestMessage();
            } else if (incomingBelow) {
                mJumpToLatest.setVisibility(View.VISIBLE);
            }
        }
    };

    private boolean isAtLatestMessage() {
        LinearLayoutManager layout = (LinearLayoutManager) mRecyclerView.getLayoutManager();
        return mAdapter.getItemCount() == 0
                || layout.findLastVisibleItemPosition() == mAdapter.getItemCount() - 1;
    }

    private void jumpToLatestMessage() {
        int latest = mAdapter.getItemCount() - 1;
        if (latest >= 0) mRecyclerView.scrollToPosition(latest);
        mJumpToLatest.setVisibility(View.GONE);
    }

    private ImageView mGalleryAttachments;
    private ImageView mCameraAttachments;
    private ImageView mStickerAttachments;
    private ImageView mMicAttachments;

    @Override
    protected long conversationIn(Intent intent) {
        Thread thread = intent.getParcelableExtra(EXTRA_THREAD);
        if (thread != null) return thread.getIdAsLong();
        String id = intent.getStringExtra(EXTRA_THREAD_ID);
        try {
            return id == null ? -1 : Long.parseLong(id);
        } catch (NumberFormatException notANumber) {
            // Then the theme is found once the thread is, which recreates the screen if its mode changes.
            return -1;
        }
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mAttachmentSaver = new AttachmentSaver(this);
        if (Build.VERSION.SDK_INT >= 34) {
            // Android's custom cross-activity preview scales the closing conversation to 90%.
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE,
                    R.anim.inbox_back_enter, R.anim.conversation_back_exit);
        }
        setContentView(isCompact(getResources().getConfiguration())
                ? R.layout.activity_message_compact : R.layout.activity_message);
        mSmartReplies = findViewById(isCompact(getResources().getConfiguration())
                ? R.id.compact_smart_replies : R.id.smart_replies);
        mToolbar = findViewById(R.id.toolbar);
        setSupportActionBar(mToolbar);

        mEditText = findViewById(R.id.edit_text);
        mSendButton = findViewById(R.id.send);
        setupAdaptiveLayout();
        Configuration configuration = getResources().getConfiguration();
        if (isCompact(configuration)) {
            mEditText.setImeOptions(mEditText.getImeOptions() | EditorInfo.IME_FLAG_NO_FULLSCREEN);
            int padding = getResources().getDimensionPixelSize(R.dimen.cover_content_padding);
            mEditText.setPaddingRelative(mEditText.getPaddingStart(), padding, mEditText.getPaddingEnd(), padding);
            mEditText.setMaxLines(CompactWindow.isCoverSized(configuration) ? 2 : 3);
        }

        setSendable(false);
        mSendButton.setOnClickListener(v -> send());
        mSendButton.setOnLongClickListener(v -> scheduleDraft());
        ViewCompat.addAccessibilityAction(mSendButton, getString(R.string.scheduled_message_action),
                (view, arguments) -> scheduleDraft());

        mEditText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                if (mSendButton.isEnabled()) {
                    send();
                }
                return true;
            }
            return false;
        });

        mEditText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateSendable();
            }

            @Override
            public void afterTextChanged(Editable s) {
                // The conversation is unknown only until onCreate has found it.
                if (mThread != null) {
                    Drafts.put(MessageActivity.this, mThread.getId(), s);
                }
            }
        });

        mEditText.setOnFragmentHiddenListener(() -> {
            clearAttachmentSelection();
            // The keyboard or a tap on the field took over from the panel: the row comes back with
            // Send, so typed text is never left without a way out.
            setAttachmentRowHidden(false);
        });

        mAttachButton = findViewById(R.id.attach);
        mAttachments = findViewById(R.id.attachments);
        mNamePill = findViewById(R.id.name_pill);
        mAttachButton.setOnClickListener(v -> setAttachmentsShown(!mAttachmentsShown));
        mTray = new ComposerTray(findViewById(R.id.composer_photos_scroll), findViewById(R.id.composer_photos),
                this::onTrayChanged);

        ViewCompat.setOnReceiveContentListener(mEditText, ComposerImages.MIME_TYPES,
                new ComposerImages(this, mTray::add));

        mManager = TextManager.getInstance(getBaseContext());
        mOrganization = new InboxOrganization(this, mManager);
        mThread = getIntent().getParcelableExtra(EXTRA_THREAD);
        if (mThread == null) {
            String id = getIntent().getStringExtra(EXTRA_THREAD_ID);
            mThread = id == null ? null : mManager.getThread(id).get();
        }
        if (mThread == null) {
            // A notification or shortcut can outlive its conversation.
            Log.w(TAG, "The conversation to open no longer exists");
            finish();
            return;
        }
        mSendSim = new SendSimPicker(this, mThread.getId(), this::recentSubscription);
        mScheduledMessages = findViewById(R.id.scheduled_messages);
        mScheduledMessages.bind(this, mManager, mThread);
        mMediaImport = new ViewModelProvider(this).get(MediaAttachmentImport.class);
        mMediaImport.importing().observe(this, importing -> onTrayChanged());
        mMediaImport.ready().observe(this, result -> {
            if (result == null) return;
            mMediaImport.consumed();
            for (Uri copy : result.copies) mTray.add(copy);
            if (result.skippedMedia) {
                Toast.makeText(this, R.string.gallery_attachment_unavailable, Toast.LENGTH_SHORT).show();
            }
        });
        useConversationTheme(mThread.getIdAsLong());
        if (mConversationInbox != null) {
            Parcelable scroll = savedInstanceState == null ? getIntent().getParcelableExtra(EXTRA_INBOX_SCROLL)
                    : savedInstanceState.getParcelable(EXTRA_INBOX_SCROLL);
            mConversationInbox.showThread(mThread.getId(), scroll);
        }
        conversationColorPreset = ColorUtils.selectedPreset(this, mThread.getIdAsLong());
        if (DEBUG) {
            Log.d(TAG, "Opening Activity for thread " + mThread);
        }

        Set<Contact> recipients = mManager.getMembersExceptMe(mThread.getLatestMessage()).get();
        String name = Utils.join(", ", recipients, Contact::getDisplayName);

        getSupportActionBar().setTitle(name);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        showConversationIdentity(recipients, name);

        int statusBarColor = ColorUtils.getDarkColor(this, mThread.getIdAsLong());
        // Paint the conversation's colour in the layout behind the transparent status bar.
        View statusBarSpace = findViewById(R.id.status_bar_space);
        if (statusBarSpace != null) {
            statusBarSpace.setBackgroundColor(statusBarColor);
            SystemBars.fill(statusBarSpace, Gravity.TOP);
            // The bar, the list and the composers reach the window's edges, so a camera cutout or a
            // navigation bar at the side has their colours behind it rather than a band of the
            // window's. Whichever composer shows sits above the navigation bar, its colour behind it.
            SystemBars.pad(mToolbar, false);
            SystemBars.pad(findViewById(R.id.list), false);
            SystemBars.pad(findViewById(R.id.text_composer), true);
            SystemBars.pad(findViewById(R.id.voice_container), true);
        } else {
            ((CoordinatorLayout) findViewById(R.id.coordinator)).setStatusBarBackgroundColor(statusBarColor);
        }
        if (mNamePill != null) {
            mNamePill.setText(name);
            mNamePill.setOnClickListener(v -> {
                mToolbarRequested = true;
                updateCompactChrome();
            });
        }
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(mComposerLayoutUpdater);

        mRecyclerView = findViewById(R.id.list);
        mRecyclerView.setHasFixedSize(false);
        mJumpToLatest = findViewById(R.id.jump_to_latest);
        mJumpToLatest.setOnClickListener(view -> jumpToLatestMessage());
        if (savedInstanceState != null && savedInstanceState.getBoolean(KEY_JUMP_TO_LATEST_SHOWN)) {
            mJumpToLatest.setVisibility(View.VISIBLE);
        }
        ViewGroup.MarginLayoutParams buttonMargins = (ViewGroup.MarginLayoutParams) mJumpToLatest.getLayoutParams();
        int buttonLeft = buttonMargins.leftMargin;
        int buttonRight = buttonMargins.rightMargin;
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.conversation_transcript), (view, insets) -> {
            Insets bars = SystemBars.of(insets);
            int left = buttonLeft + bars.left;
            int right = buttonRight + bars.right;
            if (left != buttonMargins.leftMargin || right != buttonMargins.rightMargin) {
                buttonMargins.leftMargin = left;
                buttonMargins.rightMargin = right;
                mJumpToLatest.setLayoutParams(buttonMargins);
            }
            return insets;
        });
        mSendMotion = new SentBubbleMotion(findViewById(android.R.id.content), mRecyclerView);
        mPickerHandoff = new PickerImeHandoff(findViewById(R.id.keyboard_panel),
                findViewById(R.id.container), mEditText);

        final LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        layoutManager.setStackFromEnd(true);
        // maybe add transcript mode, and show a notification of new messages
        mRecyclerView.setLayoutManager(layoutManager);

        mAdapter = new MessageAdapter(this, mManager.getMessageCursor(mThread));
        mAdapter.setOnClickListener(this);
        mRecyclerView.setTextAdapter(mAdapter);
        mManager.waitingForSmsService(mThread).observe(this,
                waiting -> mSendSim.setWaitingForService(Boolean.TRUE.equals(waiting)));
        if (savedInstanceState == null && getIntent().hasExtra(EXTRA_SEARCH_MATCH)) {
            long match = getIntent().getLongExtra(EXTRA_SEARCH_MATCH, RecyclerView.NO_ID);
            int position = mAdapter.findMessagePosition(match);
            if (position != RecyclerView.NO_POSITION) {
                layoutManager.scrollToPositionWithOffset(position, 0);
            }
        }

        mManager.registerObserver(mMessageObserver);

        // It bothers me when the keyboard doesnt collapse, remove it if you want
        mRecyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (mJumpToLatest.getVisibility() == View.VISIBLE && isAtLatestMessage()) {
                    mJumpToLatest.setVisibility(View.GONE);
                }
                updateSmartReplyVisibility();
            }

            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                super.onScrollStateChanged(recyclerView, newState);
                if (newState > 0) {
                    mEditText.hideKeyboard();
                }
            }
        });

        mGalleryAttachments = findViewById(R.id.gallery);
        mCameraAttachments = findViewById(R.id.camera_button);
        mStickerAttachments = findViewById(R.id.sticker);
        mMicAttachments = findViewById(R.id.mic);
        getOnBackPressedDispatcher().addCallback(this, mComposerBack);
        getSupportFragmentManager().addOnBackStackChangedListener(this::updateComposer);
        updateComposer();

        // Hide the camera fragment if the device has no camera
        mCameraAttachments.setVisibility(getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ? View.VISIBLE : View.GONE);
        mMicAttachments.setContentDescription(getString(R.string.voice_note));
        bindComposerShortcuts();

        if (savedInstanceState == null) {
            // This is the first time this Activity is launched. Lets check the intent to prepopulate the message.
            Text text = MessageUtils.parse(this, getIntent());
            if (text != null) {
                if (text.getAttachment() != null) {
                    // The text has an attachment. Send immediately.
                    mManager.send(text);
                } else {
                    mEditText.setText(text.getBody());
                }
            }
            // Android can end the app without saving its state, so the draft is kept on its own.
            if (mEditText.length() == 0) {
                mEditText.setText(Drafts.get(this, mThread.getId()));
                mEditText.setSelection(mEditText.length());
            }
        } else {
            ArrayList<Uri> photos = savedInstanceState.getParcelableArrayList(KEY_TRAY);
            if (photos != null) {
                mTray.restore(photos);
            }
            if (savedInstanceState.getBoolean(KEY_ATTACHMENTS_SHOWN)) {
                showAttachments(true, /* animate= */ false);
            }
        }
    }

    private void showConversationIdentity(Set<Contact> recipients, String name) {
        mHadPhoneAccess = SendSimPicker.hasPhoneAccess(this);
        if (mConversationTitle != null) mToolbar.removeView(mConversationTitle);
        mDialNumber = null;
        Configuration configuration = getResources().getConfiguration();
        boolean coverSized = CompactWindow.isCoverSized(configuration);
        View identity = getLayoutInflater().inflate(R.layout.conversation_title, mToolbar, false);
        ImageView avatar = identity.findViewById(R.id.conversation_avatar);
        if (recipients.isEmpty() || (coverSized && configuration.fontScale >= 1.5f)) {
            avatar.setVisibility(View.GONE);
        } else {
            Integer fill = recipients.size() == 1 ? conversationColor() : null;
            avatar.setImageDrawable(new ProfileDrawable(this, recipients, fill));
        }
        TextView title = identity.findViewById(R.id.conversation_name);
        title.setText(name);
        TextView number = identity.findViewById(R.id.conversation_number);
        if (recipients.size() == 1) {
            Contact recipient = recipients.iterator().next();
            String raw = recipient.getNumber();
            if (!TextUtils.isEmpty(raw)) {
                String formatted = InfoActivity.number(this, recipient);
                if (!coverSized && recipient.hasName()
                        && !TextUtils.equals(name, formatted) && !TextUtils.equals(name, raw)) {
                    number.setText(formatted);
                    number.setVisibility(View.VISIBLE);
                }
                if (PhoneNumberUtils.isGlobalPhoneNumber(raw.replaceAll("[ ()]", ""))) mDialNumber = raw;
            }
        }
        if (!coverSized && isCompact(configuration)) {
            LinearLayout labels = identity.findViewById(R.id.conversation_identity);
            labels.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) number.getLayoutParams();
            params.width = 0;
            params.weight = 1;
            params.setMarginStart(getResources().getDimensionPixelSize(R.dimen.conversation_number_spacing));
            number.setLayoutParams(params);
        }
        getSupportActionBar().setDisplayShowTitleEnabled(false);
        mToolbar.addView(identity, new Toolbar.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL));
        mConversationTitle = identity;
    }

    private void refreshContactNames() {
        Set<Contact> recipients = ContactEditor.refreshParticipants(mManager, mThread.getLatestMessage());
        String name = Utils.join(", ", recipients, Contact::getDisplayName);
        getSupportActionBar().setTitle(name);
        showConversationIdentity(recipients, name);
        if (mNamePill != null) mNamePill.setText(name);
        mAdapter.refreshContacts();
        if (mConversationInbox != null) mConversationInbox.refresh();
        invalidateOptionsMenu();
    }

    private void bindComposerShortcuts() {
        mComposerField = findViewById(R.id.composer_field);
        mComposerAction = findViewById(R.id.composer_action);
        View row = findViewById(R.id.composer_row);
        View shortcuts = findViewById(R.id.composer_shortcuts);
        if (CompactWindow.isCoverSized(getResources().getConfiguration())) {
            shortcuts.setVisibility(View.GONE);
        } else {
            int minWidth = getResources().getDimensionPixelSize(R.dimen.composer_shortcuts_min_width);
            row.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                    shortcuts.setVisibility(right - left >= minWidth ? View.VISIBLE : View.GONE));
        }
        findViewById(R.id.gallery_shortcut).setOnClickListener(v -> mGalleryAttachments.performClick());
        findViewById(R.id.sticker_shortcut).setOnClickListener(v -> mStickerAttachments.performClick());
        mVoiceShortcut = findViewById(R.id.voice_shortcut);
        mVoiceShortcut.setOnClickListener(v -> mMicAttachments.performClick());
        if (messagingTheme() == null) {
            int accent = conversationColor();
            ColorStateList fill = ColorStateList.valueOf(accent);
            ColorStateList icon = new ColorStateList(
                    new int[][] {{-android.R.attr.state_enabled}, {}},
                    new int[] {0x61FFFFFF, Color.WHITE});
            mSendButton.setBackgroundTintList(fill);
            mVoiceShortcut.setBackgroundTintList(fill);
            mSendButton.setImageTintList(icon);
            mVoiceShortcut.setImageTintList(icon);
        }
        updateSendable();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mConversationInbox != null) {
            outState.putParcelable(EXTRA_INBOX_SCROLL, mConversationInbox.scrollState());
        }
        // A panel that reopens does so with the attachments beside it.
        outState.putBoolean(KEY_ATTACHMENTS_SHOWN, mAttachmentsShown || mEditText.getFragmentVisibility());
        outState.putBoolean(KEY_JUMP_TO_LATEST_SHOWN,
                mJumpToLatest != null && mJumpToLatest.getVisibility() == View.VISIBLE);
        outState.putParcelableArrayList(KEY_TRAY, mTray.save());
    }

    private void openInDetail(Thread thread) {
        if (mThread.getId().equals(thread.getId())) return;
        Intent next = new Intent(this, MessageActivity.class).putExtra(EXTRA_THREAD, thread);
        if (mConversationInbox != null) {
            next.putExtra(EXTRA_INBOX_SCROLL, mConversationInbox.scrollState());
        }
        startActivity(next);
        finish();
    }

    private void setupAdaptiveLayout() {
        Configuration configuration = getResources().getConfiguration();
        if (MessagingPanes.canSplit(configuration.screenWidthDp) && !isInBubble()) {
            ViewGroup content = findViewById(android.R.id.content);
            View conversation = content.getChildAt(0);
            content.removeView(conversation);
            mConversationInbox = new ConversationInbox(this, this::openInDetail);
            mPanes = new MessagingPanes(this, MessagingPanes.createRail(this, this::showInbox),
                    mConversationInbox, conversation, conversation);
            setContentView(mPanes);
            conversation.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) ->
                    getSupportActionBar().setDisplayHomeAsUpEnabled(!mPanes.isSplit()));
        }
        TabletopConversation transcript = findViewById(R.id.transcript_and_composer);
        FoldObserver.observe(this, fold -> {
            transcript.acceptFold(fold);
            if (mPanes != null) mPanes.acceptFold(fold);
        });
    }

    private void showInbox() {
        if (isTaskRoot()) startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    /** Whether a window of this size gets the compact conversation. */
    @VisibleForTesting
    static boolean isCompact(Configuration configuration) {
        return configuration.screenHeightDp != Configuration.SCREEN_HEIGHT_DP_UNDEFINED
                && configuration.screenHeightDp < COMPACT_HEIGHT_DP;
    }

    @Override
    protected void onStart() {
        super.onStart();
        clearAttachmentSelection();
        mEditText.setEnabled(mManager.isDefaultSmsPackage());
        mAttachButton.setEnabled(mManager.isDefaultSmsPackage());
    }

    @Override
    protected void onStop() {
        super.onStop();
        // A rotation or a fold recreates the conversation, and the field reopens the keyboard or the
        // panel in the new one.
        if (!isChangingConfigurations()) {
            mEditText.hideKeyboard();
        }
    }

    /** The photos waiting in the composer. */
    @VisibleForTesting
    ComposerTray getTray() {
        return mTray;
    }

    /** Lets Send send once there's text or a photo waiting. */
    private void updateSendable() {
        boolean photos = mTray != null && !mTray.isEmpty();
        setSendable(photos || TextUtils.getTrimmedLength(mEditText.getText()) > 0);
        updateSmartReplyVisibility();
    }

    private void refreshSmartReplies() {
        Text latest = mAdapter.getLatestMessage();
        String anchor = SmartReplies.canSuggest(latest) ? latest.getId() : null;
        if (Objects.equals(mReplyAnchor, anchor)) return;
        mReplyAnchor = anchor;
        int request = ++mReplyRequest;
        mSmartReplies.setReplies(Collections.emptyList(), this::editSuggestedReply);
        updateSmartReplyVisibility();
        if (anchor == null) return;
        SmartReplies.suggest(this, latest).addOnCompleteListener(this, task -> {
            if (request != mReplyRequest || isFinishing()) return;
            if (task.isSuccessful()) mSmartReplies.setReplies(task.getResult(), this::editSuggestedReply);
            updateSmartReplyVisibility();
        });
    }

    private void updateSmartReplyVisibility() {
        if (mSmartReplies == null) return;
        boolean show = mSmartReplies.hasReplies() && mAdapter != null && isAtLatestMessage()
                && !mAttachmentsShown && findViewById(R.id.text_composer).getVisibility() == View.VISIBLE
                && mTray.isEmpty() && TextUtils.getTrimmedLength(mEditText.getText()) == 0
                && mManager.isDefaultSmsPackage();
        mSmartReplies.setVisibility(show ? View.VISIBLE : View.GONE);
        if (mSmartReplies.getId() == R.id.compact_smart_replies) {
            int hint = show ? R.string.compose_msg_hint_compact : R.string.compose_msg_hint_long;
            if (!TextUtils.equals(mEditText.getHint(), getText(hint))) mEditText.setHint(hint);
            int padding = getResources().getDimensionPixelSize(show
                    ? R.dimen.compact_reply_editor_padding_start : R.dimen.composer_editor_padding_start);
            if (mEditText.getPaddingStart() != padding) {
                mEditText.setPaddingRelative(padding, mEditText.getPaddingTop(),
                        mEditText.getPaddingEnd(), mEditText.getPaddingBottom());
            }
        }
    }

    private void editSuggestedReply(String suggestion) {
        if (mSmartReplies.getVisibility() != View.VISIBLE) return;
        mEditText.setText(suggestion);
        mEditText.setSelection(mEditText.length());
        mEditText.requestFocus();
    }

    public void setSendable(boolean sendable){
        boolean hasSmsRole = mManager != null && mThread != null && mManager.isDefaultSmsPackage();
        mSendButton.setEnabled(sendable && hasSmsRole && !isImportingFiles());
        mSendButton.setVisibility(sendable ? View.VISIBLE : View.GONE);
        if (mVoiceShortcut != null) {
            mVoiceShortcut.setEnabled(hasSmsRole);
            mVoiceShortcut.setVisibility(sendable ? View.GONE : View.VISIBLE);
        }
    }

    public void onAttachmentClicked(View view){
        if (view.getId() == R.id.mic) {
            if (getSupportFragmentManager().findFragmentByTag("voice-note") == null) {
                mEditText.hideKeyboard();
                getSupportFragmentManager().beginTransaction()
                        .replace(R.id.voice_container, new VoiceNoteComposer(), "voice-note")
                        .addToBackStack("voice-note").commit();
            }
            return;
        }
        clearAttachmentSelection();
        // The panel opens below the attachments, which stay in the field's place to switch between.
        if (!mAttachmentsShown) {
            showAttachments(true, /* animate= */ true);
        }
        int color = conversationColor();
        ((ImageView) view).setColorFilter(color, PorterDuff.Mode.SRC_ATOP);
        view.setEnabled(false);
        int viewId = view.getId();
        if (viewId == R.id.gallery) {
            mEditText.showFragment(GalleryFragment.newInstance());
        } else if (viewId == R.id.camera_button) {
            mEditText.showFragment(new CameraFragment());
        } else if (viewId == R.id.sticker) {
            mEditText.showFragment(new StickerFragment());

        }
        updateComposerBack();
        updateCompactChrome();
    }

    /**
     * Swaps the field for the attachments, or back. The field slides out to the
     * start as the attachments slide in from the end. Nothing is typed into a field that isn't
     * there, so the keyboard closes as the attachments come; coming back from a panel opens it in
     * the panel's place.
     */
    @MainThread
    @VisibleForTesting
    void setAttachmentsShown(boolean shown) {
        if (shown == mAttachmentsShown) {
            return;
        }
        boolean panelOpen = mEditText.getFragmentVisibility();
        if (shown) {
            if (mPickerHandoff != null) mPickerHandoff.finish();
            mEditText.hideKeyboard();
        } else if (panelOpen && mPickerHandoff != null) {
            mPickerHandoff.begin();
        }
        // While returning from a picker, keep the panel in place until the IME takes over.
        // A separate row transition can hide the editor before it gets keyboard focus.
        showAttachments(shown, /* animate= */ !panelOpen);
        if (!shown && panelOpen) {
            if (mEditText.hasFocus()) {
                mEditText.showKeyboard();
            } else {
                // Swap asks the IME to open when the editor gains focus.
                mEditText.requestFocus();
            }
        }
    }

    @MainThread
    private void showAttachments(boolean shown, boolean animate) {
        mAttachmentsShown = shown;
        if (animate) {
            TransitionManager.beginDelayedTransition((ViewGroup) findViewById(R.id.composer_row),
                    new TransitionSet()
                            .addTransition(new Slide(Gravity.START).addTarget(mComposerField))
                            .addTransition(new Slide(Gravity.END).addTarget(mAttachments))
                            .addTransition(new Fade().addTarget(mComposerAction))
                            .addTransition(new ChangeBounds()));
            mAttachButton.animate().rotation(shown ? 45f : 0f);
        } else {
            mAttachButton.setRotation(shown ? 45f : 0f);
        }
        mAttachButton.setContentDescription(getString(shown ? R.string.attach_close : R.string.attach));
        mComposerField.setVisibility(shown ? View.GONE : View.VISIBLE);
        mAttachments.setVisibility(shown ? View.VISIBLE : View.GONE);
        mComposerAction.setVisibility(shown ? View.GONE : View.VISIBLE);
        updateSmartReplyVisibility();
        updateComposerBack();
    }

    /**
     * In a short window, the bar gives way to the name pill while the keyboard or a panel is open,
     * so the conversation keeps some room above them. Tapping the pill, or closing them, brings the
     * bar back.
     */
    @MainThread
    private void updateCompactChrome() {
        if (mNamePill == null) {
            return;
        }
        boolean keyboard = mEditText.getKeyboardVisibility();
        boolean panel = mEditText.getFragmentVisibility();
        boolean inputOpen = keyboard || panel;
        if (keyboard != mCompactKeyboardOpen || panel != mCompactPanelOpen) {
            mCompactKeyboardOpen = keyboard;
            mCompactPanelOpen = panel;
            mCompactPillHidden = false;
            mCompactSingleLine = false;
            mCompactLatestAnchored = false;
        } else if (inputOpen && !mToolbarRequested && mRecyclerView != null && mRecyclerView.isLaidOut()
                && getResources().getConfiguration().fontScale >= 1.5f
                && mRecyclerView.getHeight() < getResources().getDimensionPixelSize(R.dimen.compact_min_transcript_height)) {
            // Prioritize a message over the optional title and extra draft lines in a tight window.
            mCompactPillHidden = true;
            mCompactSingleLine = keyboard;
        }
        int visibleLines = mCompactSingleLine ? 1
                : inputOpen || CompactWindow.isCoverSized(getResources().getConfiguration()) ? 2 : 3;
        if (mEditText.getMaxLines() != visibleLines) mEditText.setMaxLines(visibleLines);
        ViewGroup.LayoutParams field = mEditText.getLayoutParams();
        int fieldHeight = mCompactSingleLine ? mEditText.getLineHeight()
                + mEditText.getCompoundPaddingTop() + mEditText.getCompoundPaddingBottom()
                : ViewGroup.LayoutParams.WRAP_CONTENT;
        if (field.height != fieldHeight) {
            field.height = fieldHeight;
            mEditText.setLayoutParams(field);
        }
        if (!inputOpen) {
            mToolbarRequested = false;
        }
        boolean hideToolbar = inputOpen && !mToolbarRequested;
        int toolbarVisibility = hideToolbar ? View.GONE : View.VISIBLE;
        if (mToolbar.getVisibility() != toolbarVisibility) {
            mToolbar.setVisibility(toolbarVisibility);
        }
        int pillVisibility = hideToolbar && !mCompactPillHidden ? View.VISIBLE : View.GONE;
        if (mNamePill.getVisibility() != pillVisibility) {
            mNamePill.setVisibility(pillVisibility);
        }
        if (hideToolbar && mCompactPillHidden && !mCompactLatestAnchored) {
            anchorLatestMessageInCompactViewport();
        }
    }

    private void anchorLatestMessageInCompactViewport() {
        LinearLayoutManager manager = (LinearLayoutManager) mRecyclerView.getLayoutManager();
        int latest = mAdapter.getItemCount() - 1;
        if (latest < 0 || manager.findLastVisibleItemPosition() != latest) return;
        View message = manager.findViewByPosition(latest);
        if (message != null && message.getHeight() > mRecyclerView.getHeight()) {
            // When the whole row cannot fit, show the message first instead of its timestamp.
            mCompactLatestAnchored = true;
            manager.scrollToPositionWithOffset(latest, 0);
        }
    }

    @MainThread
    @Override
    public void setAttachmentRowHidden(boolean hidden) {
        if (mAttachmentRowHidden == hidden) return;
        mAttachmentRowHidden = hidden;
        // The attachments stand in the field's place beside +, so that whole row gives way.
        View row = findViewById(R.id.composer_row);
        ViewGroup composer = findViewById(R.id.text_composer);
        // A swap still running, such as a panel that gave up as it opened, would put its own end
        // state back when it finished.
        TransitionManager.endTransitions(composer);
        if (ViewCompat.isLaidOut(row)) {
            // The row leaves to the start as the pack row arrives from the end, and the field moves
            // with it.
            TransitionManager.beginDelayedTransition(composer, new TransitionSet()
                    .addTransition(new Slide(Gravity.START).addTarget(row))
                    .addTransition(new Fade().addTarget(row))
                    .addTransition(new ChangeBounds())
                    .setDuration(ROW_SWAP_MS)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f)));
        }
        row.setVisibility(hidden ? View.GONE : View.VISIBLE);
    }

    @MainThread
    @Override
    public void closeStickers() {
        mEditText.hideKeyboard();
    }

    private void updateComposer() {
        boolean recording = getSupportFragmentManager().findFragmentByTag("voice-note") != null;
        findViewById(R.id.text_composer).setVisibility(recording ? View.GONE : View.VISIBLE);
        findViewById(R.id.voice_container).setVisibility(recording ? View.VISIBLE : View.GONE);
        updateSmartReplyVisibility();
        updateComposerBack();
    }

    private void updateComposerBack() {
        // Leave Back to Android when closing the conversation, so it can preview the inbox.
        mComposerBack.setEnabled(mAttachmentsShown || mEditText.getFragmentVisibility()
                || getSupportFragmentManager().findFragmentByTag("voice-note") != null);
    }

    @Override public void chooseSendSubscription(@Nullable View origin, IntConsumer send) {
        if (mSendSim != null && mManager.isDefaultSmsPackage()) mSendSim.send(origin, send);
    }

    @Override public boolean sendVoiceNote(File note, int subscriptionId) {
        if (!mManager.isDefaultSmsPackage()) return false;
        mManager.send(new VoiceAttachment(Uri.fromFile(note))).usingSubscription(subscriptionId)
                .notifyWhenStored(captureSend(findViewById(R.id.voice_send))).to(mThread);
        return true;
    }

    @Override public void sendAttachment(Attachment attachment, @Nullable View origin) {
        chooseSendSubscription(origin, subscriptionId -> {
            if (!mManager.isDefaultSmsPackage()) return;
            mManager.send(attachment).usingSubscription(subscriptionId).to(mThread);
            InteractionHaptics.confirm(origin);
        });
    }

    private int recentSubscription() {
        Text latest = mAdapter == null ? null : mAdapter.getLatestMessage();
        if (latest == null) latest = mThread.getLatestMessage();
        return latest == null ? INVALID_SUBSCRIPTION_ID : latest.getSubscriptionId();
    }

    private void clearAttachmentSelection() {
        updateCompactChrome();
        mGalleryAttachments.clearColorFilter();
        mCameraAttachments.clearColorFilter();
        mStickerAttachments.clearColorFilter();
        mMicAttachments.clearColorFilter();
        int color = getResources().getColor(R.color.date_text_color);
        mGalleryAttachments.setColorFilter(color, PorterDuff.Mode.SRC_ATOP);
        mCameraAttachments.setColorFilter(color, PorterDuff.Mode.SRC_ATOP);
        mStickerAttachments.setColorFilter(color, PorterDuff.Mode.SRC_ATOP);
        mMicAttachments.setColorFilter(color, PorterDuff.Mode.SRC_ATOP);

        mGalleryAttachments.setEnabled(mManager.isDefaultSmsPackage());
        mCameraAttachments.setEnabled(mManager.isDefaultSmsPackage());
        mStickerAttachments.setEnabled(mManager.isDefaultSmsPackage());
        mMicAttachments.setEnabled(mManager.isDefaultSmsPackage());
    }

    @Override
    protected void onDestroy() {
        getWindow().getDecorView().getViewTreeObserver().removeOnGlobalLayoutListener(mComposerLayoutUpdater);
        // Photos left waiting when the conversation closes aren't kept; a rotation keeps them.
        if (mTray != null && isFinishing()) {
            mTray.discard();
        }
        if (mAdapter != null) {
            mAdapter.destroy();
            mManager.unregisterObserver(mMessageObserver);
        }
        if (mSendMotion != null) mSendMotion.destroy();
        if (mPickerHandoff != null) mPickerHandoff.destroy();
        super.onDestroy();
    }

    @Override
    public void onItemClicked(Text text) {
        if (MessageAdapter.hasFailed(text)) {
            if (text.isIncoming()) {
                mManager.downloadAttachment(text);
            } else {
                mManager.send(text);
                InteractionHaptics.confirm(mRecyclerView);
            }
        }
    }

    @Override
    public void onDeleteFailedSend(Text text) {
        deleteMessage(text);
    }

    @Override
    public void onAttachmentClicked(Text text) {
        if (text.isIncoming() && MessageAdapter.hasFailed(text)) {
            mManager.downloadAttachment(text);
        } else if (text.getAttachment() != null
                && (text.getAttachment().getType() == Attachment.Type.IMAGE
                || text.getAttachment().getType() == Attachment.Type.VIDEO)) {
            openMedia(text.getAttachment());
        }
    }

    @Override
    public void onAttachmentClicked(Text text, Attachment attachment) {
        if (text.isIncoming() && MessageAdapter.hasFailed(text)) {
            onAttachmentClicked(text);
        } else {
            openMedia(attachment);
        }
    }

    private void openMedia(Attachment attachment) {
        Intent i = new Intent(getBaseContext(), MediaActivity.class);
        i.putExtra(MediaActivity.EXTRA_ATTACHMENT, attachment);
        startActivity(i);
    }

    @Override
    public void onShareClicked(Text text) {
        if (text.getAttachment() != null && text.getAttachment().getType() == Attachment.Type.IMAGE) {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("image/png");
            share.putExtra(Intent.EXTRA_STREAM, text.getAttachment().getUri());
            startActivity(Intent.createChooser(share, "Share Image"));
        } else if (text.getAttachment() != null && text.getAttachment().getType() == Attachment.Type.VIDEO) {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("video/mpeg");
            share.putExtra(Intent.EXTRA_STREAM, text.getAttachment().getUri());
            startActivity(Intent.createChooser(share, "Share Video"));
        }

    }

    @Override
    public boolean onItemLongClicked(Text text, View... lifted) {
        // The row's handled long-click already plays Android's LONG_PRESS effect.
        Boolean starred = text.getIdAsLong() > 0 ? mOrganization.isStarred(text) : null;
        RecyclerView.ViewHolder holder = lifted.length == 0 ? null : mRecyclerView.findContainingViewHolder(lifted[0]);
        SmsReaction own = holder instanceof MessageAdapter.MessageViewHolder
                ? ((MessageAdapter.MessageViewHolder) holder).ownReaction() : null;
        return MessageActions.show(this, lifted, text, mManager.isDefaultSmsPackage(), starred, new MessageActions.Listener() {
            @Override
            public void onCopy(@NonNull Text message) {
                copy(message);
            }

            @Override
            public void onShare(@NonNull Text message) {
                onShareClicked(message);
            }

            @Override
            public void onSave(@NonNull Text message) {
                mAttachmentSaver.choose(message.getAttachments());
            }

            @Override
            public void onStar(@NonNull Text message, boolean starred) {
                Thread thread = mThread;
                STAR_EDITS.execute(() -> {
                    boolean saved = mOrganization.setStarred(thread, message, starred);
                    runOnUiThread(() -> {
                        if (isDestroyed()) return;
                        int feedback = !saved ? R.string.message_star_failed
                                : starred ? R.string.message_starred : R.string.message_unstarred;
                        Snackbar.make(mRecyclerView, feedback, Snackbar.LENGTH_SHORT)
                                .setAnchorView(R.id.text_composer)
                                .show();
                    });
                });
            }

            @Override
            public void onDetails(@NonNull Text message) {
                MessageDetails.show(MessageActivity.this, mManager, message);
            }

            @Override public SmsReaction currentReaction() {
                return own;
            }

            @Override
            public void onReaction(@NonNull Text message, @NonNull MessageReaction reaction) {
                View origin = lifted.length == 0 ? null : lifted[0];
                chooseSendSubscription(origin, subscriptionId -> {
                    mManager.send(reaction.smsBody(message, own)).usingSubscription(subscriptionId).to(mThread);
                    InteractionHaptics.confirm(mRecyclerView);
                });
            }

            @Override
            public void onDelete(@NonNull Text message) {
                deleteMessage(message);
            }
        }) != null;
    }

    private void deleteMessage(Text message) {
        if (!mManager.isDefaultSmsPackage() || !mManager.deleteMessage(message)) {
            Snackbar.make(mRecyclerView, R.string.message_delete_failed, Snackbar.LENGTH_SHORT)
                    .setAnchorView(R.id.text_composer)
                    .show();
            return;
        }

        if (mOrganization.isStarred(message)) {
            Thread thread = mThread;
            STAR_EDITS.execute(() -> mOrganization.setStarred(thread, message, false));
        }
        // Refresh even when the provider doesn't publish a conversation change.
        mMessageObserver.notifyDataChanged();
        if (mAdapter.getItemCount() == 0) {
            ShortcutManagerCompat.removeLongLivedShortcuts(this, Collections.singletonList(mThread.getId()));
        }
        if (mConversationInbox != null) mConversationInbox.refresh();
        setResult(RESULT_OK);
    }

    /**
     * Copies a message's text. From Android 13 the system confirms a copy itself, so the app says
     * so only before that.
     */
    private void copy(Text text) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text.getBody()));
        InteractionHaptics.confirm(mRecyclerView);
        if (Build.VERSION.SDK_INT < 33) {
            Snackbar.make(mRecyclerView, R.string.message_text_copied, Snackbar.LENGTH_SHORT)
                    .setAnchorView(R.id.text_composer)
                    .show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mRecyclerView != null) mRecyclerView.restoreTextScale();
        if (mThread == null) return;
        if (conversationColorPreset != ColorUtils.selectedPreset(this, mThread.getIdAsLong())) {
            recreate();
            return;
        }
        // The SIM picker and system settings can grant access without opening group info.
        if (mHadPhoneAccess != SendSimPicker.hasPhoneAccess(this)) {
            refreshContactNames();
            setResult(RESULT_OK);
        }
        // A bubble lasts only as long as its notification, so a conversation open in a bubble leaves
        // the notification posted. Android keeps it out of the shade while the bubble is open.
        if (!isInBubble()) {
            MessageBasedNotificationManager.from(this).cancelThread(mThread.getId());
        }
        mManager.markAsRead(mThread);
        sActiveThread = mThread;
        if (!mSmartReplies.hasReplies()) mReplyAnchor = null;
        refreshSmartReplies();
        updateSendable();
    }

    /** Whether this conversation is open in a notification bubble rather than in a window of its own. */
    @MainThread
    private boolean isInBubble() {
        if (Build.VERSION.SDK_INT >= 31) {
            return isLaunchedFromBubble();
        }
        // The activity's window manager reports the display its window is on. Context#getDisplay()
        // on Android 11 throws for a context it doesn't consider visual.
        return Build.VERSION.SDK_INT >= 29 && isBubbleDisplay(getWindowManager().getDefaultDisplay());
    }

    /**
     * Whether the display is one Android 10 and 11 make for a bubble: a private virtual display that
     * shows only the bubble's activity. Those versions have no other way to tell.
     */
    @VisibleForTesting
    static boolean isBubbleDisplay(@Nullable Display display) {
        return display != null
                && display.getDisplayId() != Display.DEFAULT_DISPLAY
                && (display.getFlags() & Display.FLAG_PRIVATE) != 0;
    }

    @Override
    protected void onPause() {
        if (mSendMotion != null) mSendMotion.clear();
        if (mPickerHandoff != null) mPickerHandoff.finish();
        sActiveThread = null;
        super.onPause();
    }

    public void log(String message){
        if (DEBUG) {
            Log.d(TAG, message);
        }
    }

    protected void send() {
        if (isImportingFiles()) return;
        chooseSendSubscription(mSendButton, subscriptionId -> send(mSendButton, subscriptionId));
    }

    private boolean scheduleDraft() {
        if (mSchedulingDraft || isImportingFiles() || !mManager.isDefaultSmsPackage()) return false;
        String body = mEditText.getText().toString();
        List<Uri> photos = new ArrayList<>(mTray.getPhotos());
        if (photos.isEmpty() && TextUtils.getTrimmedLength(body) == 0) return false;
        mScheduledMessages.chooseTime(System.currentTimeMillis() + 60 * 60 * 1000, when ->
                chooseSendSubscription(mSendButton, subscription -> {
                    if (mSchedulingDraft || isImportingFiles()) return;
                    mSchedulingDraft = true;
                    List<Attachment> attachments = new ArrayList<>(photos.size());
                    for (Uri uri : photos) attachments.add(photo(uri));
                    mScheduledMessages.schedule(body, attachments, subscription, when, scheduled -> {
                        mSchedulingDraft = false;
                        if (scheduled && body.contentEquals(mEditText.getText()) && photos.equals(mTray.getPhotos())) {
                            mTray.clearSent();
                            mEditText.setText(null);
                        }
                    });
                }));
        return true;
    }

    private boolean send(@Nullable View origin, int subscriptionId) {
        if (mSchedulingDraft || isImportingFiles() || !mManager.isDefaultSmsPackage()) return false;
        final String message = mEditText.getText().toString();
        List<Uri> photos = mTray.getPhotos();
        if (photos.isEmpty() && TextUtils.getTrimmedLength(message) == 0) return false;
        String token = captureSend(origin);
        if (photos.isEmpty()) {
            mManager.send(message).usingSubscription(subscriptionId).notifyWhenStored(token).to(mThread);
        } else {
            // One message carries the text and every photo waiting, as MMS allows.
            TextManager.Builder builder = TextUtils.getTrimmedLength(message) > 0
                    ? mManager.send(message, photo(photos.get(0)))
                    : mManager.send(photo(photos.get(0)));
            for (int i = 1; i < photos.size(); i++) {
                builder.addAttachment(photo(photos.get(i)));
            }
            builder.usingSubscription(subscriptionId).notifyWhenStored(token).to(mThread);
            mTray.clearSent();
        }
        InteractionHaptics.confirm(mRecyclerView);
        mEditText.setText(null);
        return true;
    }

    @Nullable
    private String captureSend(@Nullable View origin) {
        return mSendMotion == null ? null : mSendMotion.capture(origin);
    }

    private Attachment photo(Uri media) {
        return ComposerImages.attachmentFor(this, media);
    }

    @Override
    public int pickOrder(@NonNull Uri uri) {
        return mTray.orderOf(uri);
    }

    @Override
    public void togglePick(@NonNull Uri uri) {
        mTray.toggle(uri);
    }

    @Override
    public boolean isImportingFiles() {
        return mMediaImport != null && mMediaImport.isImporting();
    }

    @Override
    public void browseFiles() {
        if (isImportingFiles()) return;
        try {
            mOpenFiles.launch(new String[] {"image/*", "video/*"});
        } catch (ActivityNotFoundException noFilesApp) {
            Toast.makeText(this, R.string.gallery_files_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void importFiles(@NonNull List<Uri> media) {
        if (media.isEmpty() || mMediaImport == null || isImportingFiles()) return;
        Toast.makeText(this, R.string.gallery_adding_attachments, Toast.LENGTH_SHORT).show();
        mMediaImport.importMedia(this, media);
    }

    @Override
    public int sendablePicks() {
        return !isImportingFiles() && mManager.isDefaultSmsPackage() ? mTray.getPhotos().size() : 0;
    }

    @Override
    public void sendPicks() {
        if (sendablePicks() == 0) return;
        View origin = findViewById(R.id.send_picks);
        chooseSendSubscription(origin, subscriptionId -> {
            if (send(origin, subscriptionId)) {
                // Back in the conversation, with the field and its Send button where the panel was.
                mEditText.hideKeyboard();
                setAttachmentsShown(false);
            }
        });
    }

    @Override
    public int conversationColor() {
        return messagingTheme() == null ? ColorUtils.conversationFill(this, mThread.getIdAsLong())
                : messagingTheme().color("accent");
    }

    /** Lets Send send or not, and shows the gallery panel's picks as they now are. */
    private void onTrayChanged() {
        updateSendable();
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof GalleryFragment) {
                ((GalleryFragment) fragment).onPicksChanged();
            }
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_messages, menu);
        menu.findItem(R.id.action_conversation_call).setVisible(mDialNumber != null);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        if (mSendSim != null) mSendSim.prepareMenu(menu.findItem(R.id.action_message_sim));
        if (mThread != null) {
            menu.findItem(R.id.action_conversation_spam).setTitle(mOrganization.isSpam(mThread)
                    ? R.string.spam_not_spam : R.string.spam_actions);
            SubMenu notifications = menu.findItem(R.id.action_conversation_notifications).getSubMenu();
            boolean muted = ConversationNotifications.isMuted(this, mThread.getId());
            notifications.setGroupVisible(R.id.conversation_mute_durations, !muted);
            notifications.findItem(R.id.action_unmute).setVisible(muted);
            notifications.findItem(R.id.action_conversation_notification_settings)
                    .setVisible(Build.VERSION.SDK_INT >= 26 && mThread.getLatestMessage() != null);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == android.R.id.home) {
            finish();
            return true;
        } else if (id == R.id.action_message_sim && mSendSim != null) {
            mSendSim.pickPreference();
            return true;
        } else if (id == R.id.action_conversation_notification_settings && mThread != null
                && Build.VERSION.SDK_INT >= 26) {
            Text latest = mThread.getLatestMessage();
            if (latest != null) {
                try {
                    ConversationNotifications.openSettings(this, latest);
                } catch (ActivityNotFoundException | SecurityException unavailable) {
                    Snackbar.make(mToolbar, R.string.conversation_notification_settings_unavailable,
                            Snackbar.LENGTH_SHORT).show();
                }
            }
            return true;
        } else if (mThread != null && (id == R.id.action_mute_one_hour || id == R.id.action_mute_eight_hours
                || id == R.id.action_mute_always || id == R.id.action_unmute)) {
            setConversationMute(id);
            return true;
        } else if (id == R.id.action_conversation_spam && mThread != null) {
            Thread selected = mThread;
            SpamActions.show(this, mManager, mOrganization, selected, () -> {
                setResult(RESULT_OK);
                if (selected.getId().equals(mThread.getId()) && mOrganization.isSpam(selected)) finish();
                else {
                    invalidateOptionsMenu();
                    if (mConversationInbox != null) mConversationInbox.refresh();
                }
            });
            return true;
        } else if (id == R.id.action_conversation_call && mDialNumber != null) {
            try {
                startActivity(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", mDialNumber, null)));
            } catch (ActivityNotFoundException noDialer) {
                Snackbar.make(mToolbar, R.string.conversation_call_unavailable, Snackbar.LENGTH_SHORT).show();
            }
            return true;
        } else if (id == R.id.action_info) {
            Intent i = new Intent(this, InfoActivity.class);
            i.putExtra(EXTRA_THREAD, mThread);
            openDetails.launch(i);
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    private void setConversationMute(int action) {
        long endTime;
        if (action == R.id.action_unmute) {
            endTime = 0;
        } else if (action == R.id.action_mute_always) {
            endTime = Long.MAX_VALUE;
        } else {
            int hours = action == R.id.action_mute_one_hour ? 1 : 8;
            endTime = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(hours);
        }
        ConversationNotifications.setMutedUntil(this, mThread.getId(), endTime);
        invalidateOptionsMenu();
        Snackbar.make(mToolbar, endTime == 0 ? R.string.conversation_notifications_unmuted
                : R.string.conversation_notifications_muted, Snackbar.LENGTH_SHORT).show();
    }

}
