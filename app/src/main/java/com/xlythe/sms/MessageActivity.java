package com.xlythe.sms;

import com.xlythe.textmanager.text.VoiceAttachment;
import android.net.Uri;
import java.io.File;
import com.xlythe.sms.voice.VoiceNoteComposer;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PorterDuff;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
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
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageView;
import android.widget.Toast;

import com.google.android.material.appbar.AppBarLayout;
import com.xlythe.manager.notifications.messages.MessageBasedNotificationManager;
import com.xlythe.sms.adapter.MessageAdapter;
import com.xlythe.sms.fragment.CameraFragment;
import com.xlythe.sms.fragment.GalleryFragment;
import com.xlythe.sms.fragment.StickerFragment;
import com.xlythe.sms.util.ColorUtils;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.swap.SwapEditText;
import com.xlythe.textmanager.MessageObserver;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;
import com.xlythe.textmanager.text.util.MessageUtils;
import com.xlythe.textmanager.text.util.Utils;

import java.util.Set;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.ActionMode;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

public class MessageActivity extends AppCompatActivity
        implements MessageAdapter.OnClickListener, VoiceNoteComposer.Listener, StickerFragment.Host {
    /** How long the attachment row takes to leave for the sticker manager's pack row, or come back. */
    private static final long ROW_SWAP_MS = 300;

    private static final String TAG = TextManager.class.getSimpleName();
    // Debug logs include conversation contents, so they stay off in builds people use.
    private static final boolean DEBUG = false;

    public static final String EXTRA_THREAD = "thread";
    /* ChooserTargetService cannot send Parcelables, so we make do with just the id */
    public static final String EXTRA_THREAD_ID = "thread_id";

    private static Thread sActiveThread = null;

    public static boolean isVisible(String threadId) {
        if (sActiveThread != null) {
            return threadId.equals(sActiveThread.getId());
        }
        return false;
    }

    private AppBarLayout mAppbar;
    private SwapEditText mEditText;
    private ImageView mSendButton;
    /**
     * True while the attachment row is hidden for the sticker manager's pack row. Kept here
     * because the row reports itself visible until its exit finishes.
     */
    private boolean mAttachmentRowHidden;
    private Thread mThread;
    private TextManager mManager;
    private RecyclerView mRecyclerView;
    private MessageAdapter mAdapter;
    private final MessageObserver mMessageObserver = new MessageObserver() {
        @Override
        public void notifyDataChanged() {
            boolean scroll = isScrolledToBottom(mRecyclerView);
            mAdapter.swapCursor(mManager.getMessageCursor(mThread));
            // Messages that arrive while the conversation is in the background stay unread.
            if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
                mManager.markAsRead(mThread);
            }
            if (scroll) {
                mRecyclerView.scrollToPosition(mAdapter.getItemCount() - 1);
            }
        }

        private boolean isScrolledToBottom(RecyclerView recyclerView) {
            if (recyclerView.getAdapter().getItemCount() != 0) {
                int lastVisibleItemPosition = ((LinearLayoutManager) recyclerView.getLayoutManager()).findLastVisibleItemPosition();
                if (lastVisibleItemPosition != RecyclerView.NO_POSITION) {
                    if (lastVisibleItemPosition == recyclerView.getAdapter().getItemCount() - 1) {
                        // The last item is visible. Fully (or at least mostly) scrolled.
                        return true;
                    }
                }
            }
            return false;
        }
    };

    private final ActionModeCallback mActionModeCallback = new ActionModeCallback();
    private ActionMode mActionMode;

    private ImageView mGalleryAttachments;
    private ImageView mCameraAttachments;
    private ImageView mStickerAttachments;
    private ImageView mMicAttachments;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_message);
        getSupportFragmentManager().addOnBackStackChangedListener(this::updateComposer);
        updateComposer();
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (getSupportFragmentManager().findFragmentByTag("voice-note") != null) {
                    getSupportFragmentManager().popBackStack();
                } else if (mEditText.getFragmentVisibility()) {
                    mEditText.hideKeyboard();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        mAppbar = findViewById(R.id.appbar);

        mEditText = findViewById(R.id.edit_text);
        mSendButton = findViewById(R.id.send);

        setSendable(false);
        mSendButton.setOnClickListener(v -> send());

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
                setSendable(TextUtils.getTrimmedLength(s) > 0);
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

        // Keyboard stickers and GIFs go out at once; pasted or dropped images are confirmed first.
        ViewCompat.setOnReceiveContentListener(mEditText, ComposerImages.MIME_TYPES, new ComposerImages(this,
                image -> mManager.send(new ImageAttachment(image, Attachment.Type.HIGH_RES_IMAGE)).to(mThread)));

        mManager = TextManager.getInstance(getBaseContext());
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
        if (DEBUG) {
            Log.d(TAG, "Opening Activity for thread " + mThread);
        }

        String name = Utils.join(", ", mManager.getMembersExceptMe(mThread.getLatestMessage()).get(), Contact::getDisplayName);

        getSupportActionBar().setTitle(name);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);

        int statusBarColor = ColorUtils.getDarkColor(mThread.getIdAsLong());
        getWindow().setStatusBarColor(statusBarColor);
        // From Android 15 the window reaches under a transparent status bar, so the layout draws the
        // conversation's colour there itself. Before that it has no status bar to draw.
        ((CoordinatorLayout) findViewById(R.id.coordinator)).setStatusBarBackgroundColor(statusBarColor);

        mRecyclerView = (RecyclerView) findViewById(R.id.list);
        mRecyclerView.setHasFixedSize(false);

        final LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        layoutManager.setStackFromEnd(true);
        // maybe add transcript mode, and show a notification of new messages
        mRecyclerView.setLayoutManager(layoutManager);

        mAdapter = new MessageAdapter(this, mManager.getMessageCursor(mThread));
        mAdapter.setOnClickListener(this);
        mRecyclerView.setAdapter(mAdapter);

        mManager.registerObserver(mMessageObserver);

        // It bothers me when the keyboard doesnt collapse, remove it if you want
        mRecyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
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

        // Hide the camera fragment if the device has no camera
        mCameraAttachments.setVisibility(getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ? View.VISIBLE : View.GONE);
        mMicAttachments.setContentDescription(getString(R.string.voice_note));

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
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        clearAttachmentSelection();
        mEditText.setEnabled(mManager.isDefaultSmsPackage());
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

    public void setSendable(boolean sendable){
        mSendButton.setEnabled(sendable && mManager.isDefaultSmsPackage());
        if (sendable && mManager.isDefaultSmsPackage()) {
            mSendButton.setColorFilter(ColorUtils.getColor(mThread.getIdAsLong()), PorterDuff.Mode.SRC_ATOP);
        } else {
            mSendButton.clearColorFilter();
            int color = getResources().getColor(R.color.button);
            mSendButton.setColorFilter(color, PorterDuff.Mode.SRC_ATOP);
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
        int color = ColorUtils.getColor(mThread.getIdAsLong());
        ((ImageView) view).setColorFilter(color, PorterDuff.Mode.SRC_ATOP);
        Text text = mThread.getLatestMessage();

        view.setEnabled(false);
        int viewId = view.getId();
        if (viewId == R.id.gallery) {
            mEditText.showFragment(GalleryFragment.newInstance(text, color));
        } else if (viewId == R.id.camera_button) {
            mEditText.showFragment(CameraFragment.newInstance(text));
        } else if (viewId == R.id.sticker) {
            mEditText.showFragment(StickerFragment.newInstance(text));

        }
    }

    @MainThread
    @Override
    public void setAttachmentRowHidden(boolean hidden) {
        if (mAttachmentRowHidden == hidden) return;
        mAttachmentRowHidden = hidden;
        View row = findViewById(R.id.attachments);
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
    }

    @Override public boolean sendVoiceNote(File note) {
        if (!mManager.isDefaultSmsPackage()) return false;
        mManager.send(new VoiceAttachment(Uri.fromFile(note))).to(mThread);
        return true;
    }

    private void clearAttachmentSelection() {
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
        if (mAdapter != null) {
            mAdapter.destroy();
            mManager.unregisterObserver(mMessageObserver);
        }
        super.onDestroy();
    }

    @Override
    public void onItemClicked(Text text) {
        if (mActionMode != null) {
            toggleSelection(text);
        } else if (MessageAdapter.hasFailed(text)) {
            if (text.isIncoming()) {
                mManager.downloadAttachment(text);
            } else {
                mManager.send(text);
            }
        }
    }

    @Override
    public void onAttachmentClicked(Text text) {
        if (MessageAdapter.hasFailed(text)) {
            if (text.isIncoming()) {
                mManager.downloadAttachment(text);
            } else {
                mManager.send(text);
            }
        } else if (text.getAttachment() != null
                && (text.getAttachment().getType() == Attachment.Type.IMAGE
                || text.getAttachment().getType() == Attachment.Type.VIDEO)) {
            Intent i = new Intent(getBaseContext(), MediaActivity.class);
            i.putExtra(MediaActivity.EXTRA_ATTACHMENT, text.getAttachment());
            startActivity(i);
        }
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
    public boolean onItemLongClicked(Text text) {
        if (mActionMode == null) {
            mActionMode = startSupportActionMode(mActionModeCallback);
        }
        toggleSelection(text);
        return true;
    }

    private void toggleSelection(Text text) {
        mAdapter.toggleSelection(text);
        int count = mAdapter.getSelectedItemCount();

        if (count == 0) {
            mActionMode.finish();
        } else {
            mActionMode.setTitle(getString(R.string.title_selection, count));
            mActionMode.invalidate();
        }
    }

    private class ActionModeCallback implements ActionMode.Callback {

        @Override
        public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            mode.getMenuInflater().inflate (R.menu.menu_message, menu);
            menu.findItem(R.id.menu_remove).setVisible(mManager.isDefaultSmsPackage());
            SystemBars.setActionModeShowing(getWindow(), true);
            return true;
        }

        @Override
        public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            mRecyclerView.setNestedScrollingEnabled(false);
            mAppbar.setExpanded(true);
            return false;
        }

        @Override
        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            Set<Text> texts = mAdapter.getSelectedItems();
            int itemId = item.getItemId();
            if (itemId == R.id.menu_remove) {
                mManager.delete(texts);
                mAdapter.clearSelection();
                mode.finish();
                return true;
            }
            if (itemId == R.id.menu_copy) {
                StringBuilder copy = new StringBuilder();
                for (Text text : texts) {
                    if (copy.length() > 0) {
                        copy.append("\n");
                    }
                    if (!TextUtils.isEmpty(text.getBody())) {
                        copy.append(text.getBody());
                    }
                }
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData clip = ClipData.newPlainText(getString(R.string.app_name), copy);
                clipboard.setPrimaryClip(clip);
                Toast.makeText(getBaseContext(), R.string.message_text_copied, Toast.LENGTH_SHORT).show();
                mode.finish();
                return true;
            }
            return false;
        }

        @Override
        public void onDestroyActionMode(ActionMode mode) {
            mode.finish();
            mAdapter.clearSelection();
            mActionMode = null;
            SystemBars.setActionModeShowing(getWindow(), false);
            mRecyclerView.setNestedScrollingEnabled(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // A bubble lasts only as long as its notification, so a conversation open in a bubble leaves
        // the notification posted. Android keeps it out of the shade while the bubble is open.
        if (!isInBubble()) {
            MessageBasedNotificationManager.from(this).cancelThread(mThread.getId());
        }
        mManager.markAsRead(mThread);
        sActiveThread = mThread;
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
        sActiveThread = null;
        super.onPause();
    }

    public void log(String message){
        if (DEBUG) {
            Log.d(TAG, message);
        }
    }

    protected void send() {
        final String message = mEditText.getText().toString();
        mManager.send(message).to(mThread);
        mEditText.setText(null);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_messages, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == android.R.id.home) {
            finish();
            return true;
        } else if (id == R.id.action_info) {
            Intent i = new Intent(this, InfoActivity.class);
            i.putExtra(EXTRA_THREAD, mThread);
            startActivity(i);
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

}
