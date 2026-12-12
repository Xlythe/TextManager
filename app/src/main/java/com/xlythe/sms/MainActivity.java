package com.xlythe.sms;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import com.xlythe.messaging.theme.MessagingTheme;
import androidx.appcompat.view.ActionMode;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.HapticFeedbackConstantsCompat;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.behavior.SwipeDismissBehavior;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.snackbar.BaseTransientBottomBar;
import com.google.android.material.snackbar.Snackbar;
import com.xlythe.manager.notifications.messages.MessageBasedNotificationManager;
import com.xlythe.sms.InboxOrganization.Folder;
import com.xlythe.sms.adapter.ThreadAdapter;
import com.xlythe.sms.decoration.HeadersDecoration;
import com.xlythe.sms.decoration.ThreadsItemDecoration;
import com.xlythe.sms.drawable.ProfileDrawable;
import com.xlythe.sms.service.FetchChooserTargetService;
import com.xlythe.sms.util.ArrayUtils;
import com.xlythe.sms.util.ColorUtils;
import com.xlythe.sms.util.CompactWindow;
import com.xlythe.sms.util.ShortcutUtils;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.sms.view.FoldObserver;
import com.xlythe.sms.view.MessagingPanes;
import com.xlythe.textmanager.MessageObserver;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Mock.Telephony;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.xlythe.sms.util.PermissionUtils.hasPermissions;

public class MainActivity extends ThemedMessagingActivity implements ThreadAdapter.OnClickListener {
    static final String[] REQUIRED_PERMISSIONS;
    private static final String[] OPTIONAL_PERMISSIONS;

    static {
        if (Build.VERSION.SDK_INT >= 26) {
            REQUIRED_PERMISSIONS = new String[] {
                    Manifest.permission.SEND_SMS,
                    Manifest.permission.RECEIVE_SMS,
                    Manifest.permission.RECEIVE_MMS,
                    Manifest.permission.READ_SMS,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.READ_PHONE_NUMBERS,
            };
        } else {
            REQUIRED_PERMISSIONS = new String[] {
                    Manifest.permission.SEND_SMS,
                    Manifest.permission.RECEIVE_SMS,
                    Manifest.permission.RECEIVE_MMS,
                    Manifest.permission.READ_SMS,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.READ_PHONE_STATE,
            };
        }
        OPTIONAL_PERMISSIONS = Build.VERSION.SDK_INT >= 33
                ? new String[] {Manifest.permission.POST_NOTIFICATIONS}
                : new String[0];
    }

    private static final int REQUEST_CODE_REQUIRED_PERMISSIONS = 1;
    private static final int REQUEST_CODE_DEFAULT_SMS = 1001;
    private static final int REQUEST_CODE_BUBBLE_NOTIFICATIONS = 1003;

    private static final int TOOLBAR_SCROLL_FLAGS =
            AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL
                    | AppBarLayout.LayoutParams.SCROLL_FLAG_ENTER_ALWAYS
                    | AppBarLayout.LayoutParams.SCROLL_FLAG_SNAP;

    private static final String KEY_REQUEST_PERMISSIONS_FLAG = "request_permissions";
    private static final String KEY_REQUEST_BUBBLE_PERMISSIONS_FLAG = "request_bubble_permissions";
    private static final String KEY_INBOX_FILTER = "inbox_filter";
    static final String EXTRA_FOLDER = "open_inbox_folder";
    private static final Executor INBOX_EDITS = Executors.newSingleThreadExecutor();

    private TextManager mManager;
    private InboxOrganization mOrganization;
    private Folder mFolder;
    private Thread.ThreadCursor mThreads;

    private ViewGroup mEmptyState;
    private AppBarLayout mAppBar;
    private Toolbar mToolbar;
    private ExtendedFloatingActionButton mFab;
    private ChipGroup mInboxFilters;
    private InboxFilter mInboxFilter = InboxFilter.ALL;
    private final ExecutorService mInboxWorker = Executors.newSingleThreadExecutor();
    @Nullable private Future<?> mFilterJob;
    private int mFilterRequest;
    private boolean mComposeInToolbar;
    private RecyclerView mRecyclerView;
    private MessagingPanes mPanes;
    private ThreadAdapter mAdapter;
    /** The list's section headers, once the list is built; null before that. */
    @Nullable
    private HeadersDecoration mHeaders;
    private final MessageObserver mMessageObserver = new MessageObserver() {
        @SuppressLint("InlinedApi")
            @Override
        public void notifyDataChanged() {
            mThreads = mManager.getThreadCursor();
            mAdapter.swapCursor(mThreads);
                refreshFilter(false);
            updateShortcuts();
        }
    };
    private final ActivityResultLauncher<Intent> openConversation = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && mAdapter != null
                        && mManager.isDefaultSmsPackage() && hasPermissions(this, REQUIRED_PERMISSIONS)) {
                    mMessageObserver.notifyDataChanged();
                }
            });

    private final ActionModeCallback mActionModeCallback = new ActionModeCallback();
    private ActionMode mActionMode;

    private boolean mActionBarCollapsed = false;
    private final OnBackPressedCallback mFolderBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            if (mActionMode != null) mActionMode.finish();
            else showFolder(Folder.INBOX);
        }
    };

    /** The snackbar asking for bubbles while it shows, so a return to the list doesn't stack another. */
    @Nullable
    private Snackbar mBubblePrompt;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mFolder = Folder.named(savedInstanceState == null ? getIntent().getStringExtra(EXTRA_FOLDER)
                : savedInstanceState.getString(EXTRA_FOLDER));
        getOnBackPressedDispatcher().addCallback(this, mFolderBack);
        View inbox = getLayoutInflater().inflate(R.layout.activity_main, null);
        TextView detail = new TextView(this);
        detail.setText(R.string.open_conversation_hint);
        detail.setGravity(Gravity.CENTER);
        int padding = getResources().getDimensionPixelSize(R.dimen.fab_margin);
        detail.setPadding(padding, padding, padding, padding);
        mPanes = new MessagingPanes(this, MessagingPanes.createRail(this,
                () -> {
                    if (mRecyclerView.getAdapter() != null) mRecyclerView.smoothScrollToPosition(0);
                }), inbox, detail, inbox);
        setContentView(mPanes);
        FoldObserver.observe(this, mPanes::acceptFold);

        MessageBasedNotificationManager.from(this).cancelAll();

        mManager = TextManager.getInstance(getApplicationContext());
        mOrganization = new InboxOrganization(this, mManager);

        mToolbar = findViewById(R.id.toolbar);
        mComposeInToolbar = CompactWindow.isCoverSized(getResources().getConfiguration());
        if (mComposeInToolbar) {
            mToolbar.setMinimumHeight(getResources().getDimensionPixelSize(R.dimen.compact_toolbar_height));
            findViewById(R.id.band).setMinimumHeight(0);
            findViewById(R.id.empty_illustration).setVisibility(View.GONE);
            findViewById(R.id.empty_text).setPadding(0, 0, 0, 0);
        }
        setSupportActionBar(mToolbar);
        mAppBar = findViewById(R.id.appbar);
        mAppBar.addOnOffsetChangedListener((appBarLayout, verticalOffset) -> mActionBarCollapsed = verticalOffset < 0);

        // The rows scroll up under the sheet's rounded top, not past it.
        findViewById(R.id.sheet).setClipToOutline(true);

        mRecyclerView = findViewById(R.id.list);
        mEmptyState = findViewById(R.id.empty_state);
        mRecyclerView.setHasFixedSize(false);
        mRecyclerView.setLayoutManager(new LinearLayoutManager(this));

        mFab = findViewById(R.id.fab);
        if (mComposeInToolbar) {
            mFab.setVisibility(View.GONE);
        }
        mFab.setEnabled(false);
        mFab.setOnClickListener(v -> startActivity(new Intent(this, ComposeActivity.class)));
        setUpInboxHeader(savedInstanceState);
        ConversationState.get(this).receivedWhileArchived().observe(this, thread -> {
            if (mAdapter != null && mFab.isEnabled()) mMessageObserver.notifyDataChanged();
        });
        new InboxSwipe(mRecyclerView, () -> mFab.isEnabled() && mActionMode == null && mFolder != Folder.SPAM,
                () -> mFolder == Folder.ARCHIVE, this::onConversationSwiped);
        mRecyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (mComposeInToolbar || !mFab.isEnabled()) return;
                boolean extend = !recyclerView.canScrollVertically(-1);
                if (mFab.isExtended() == extend) return;
                if (extend) mFab.extend();
                else mFab.shrink();
            }
        });

        // The amount of room for conversations can change with the rows, insets or window size.
        mRecyclerView.getViewTreeObserver().addOnGlobalLayoutListener(this::updateToolbarScroll);

        // The window reaches under the system bars. The app bar pads itself for the
        // status bar; the toolbar's sides and the button keep clear of the rest. The rows reach both
        // sides of the window and pad their content instead, so no band of background shows beside
        // them in landscape. The headers are laid out once, so they're redone when the sides change.
        SystemBars.pad(mToolbar, false);
        SystemBars.pad(findViewById(R.id.band), false);
        SystemBars.pad(findViewById(R.id.layout_default_sms), true);
        SystemBars.padRows(mRecyclerView, () -> {
            if (mHeaders != null) {
                mHeaders.invalidateHeaders();
            }
        });
        ViewGroup.MarginLayoutParams fab = (ViewGroup.MarginLayoutParams) mFab.getLayoutParams();
        int fabLeft = fab.leftMargin;
        int fabRight = fab.rightMargin;
        ViewCompat.setOnApplyWindowInsetsListener(mFab, (v, insets) -> {
            Insets bars = SystemBars.of(insets);
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            params.setMargins(fabLeft + bars.left, params.topMargin, fabRight + bars.right, params.bottomMargin);
            v.setLayoutParams(params);
            return insets;
        });
        // With gesture navigation nothing stands behind the handle, so a row scrolling under it reads
        // as struck through. The space there gets the veil the system draws behind three buttons.
        View navigationBarSpace = findViewById(R.id.navigation_bar_space);
        SystemBars.fillBottomWithScrim(navigationBarSpace,
                messagingTheme() == null ? ContextCompat.getColor(this, R.color.navigation_bar_scrim)
                        : messagingTheme().color("surface"));
        View.OnLayoutChangeListener updateOverlap = (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                updateInboxBottomOverlap();
        mFab.addOnLayoutChangeListener(updateOverlap);
        navigationBarSpace.addOnLayoutChangeListener(updateOverlap);
    }

    private void setUpInboxHeader(@Nullable Bundle state) {
        findViewById(R.id.inbox_search).setOnClickListener(view -> {
            if (mFab.isEnabled()) startActivity(new Intent(this, MessageSearchActivity.class));
        });
        findViewById(R.id.inbox_avatar).setOnClickListener(view -> openSettings());
        mInboxFilters = findViewById(R.id.inbox_filters);
        if (state != null) mInboxFilter = InboxFilter.forChip(state.getInt(KEY_INBOX_FILTER));
        mInboxFilters.check(mInboxFilter.chipId);
        mInboxFilters.setOnCheckedStateChangeListener((group, selected) -> {
            if (selected.isEmpty()) return;
            InboxFilter filter = InboxFilter.forChip(selected.get(0));
            if (filter == mInboxFilter) return;
            if (mActionMode != null) mActionMode.finish();
            mInboxFilter = filter;
            mAppBar.setExpanded(true, false);
            mRecyclerView.scrollToPosition(0);
            if (mAdapter != null && mFab.isEnabled()) refreshFilter(true);
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt(KEY_INBOX_FILTER, mInboxFilter.chipId);
        state.putString(EXTRA_FOLDER, mFolder.name());
    }

    @SuppressLint("NewApi")
    @Override
    protected void onResume() {
        super.onResume();

        if (mManager.isDefaultSmsPackage() && hasPermissions(this, REQUIRED_PERMISSIONS)) {
            loadThreads();
        } else if (!mManager.isDefaultSmsPackage()) {
            defaultSmsNotGranted();
        } else if (hasRequestedPermissions()) {
            requiredPermissionsNotGranted();
        } else {
            markHasRequestedPermissions();
            ActivityCompat.requestPermissions(this, ArrayUtils.concat(REQUIRED_PERMISSIONS, OPTIONAL_PERMISSIONS), REQUEST_CODE_REQUIRED_PERMISSIONS);

        }

        // Apps cannot show notifications as bubbles by default. This will prompt the user to enable the feature.
        MessageBasedNotificationManager notificationManager = MessageBasedNotificationManager.from(this);
        boolean hasNotificationPermissions = Build.VERSION.SDK_INT < 33 || hasPermissions(this, Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT >= 30
                && hasNotificationPermissions
                && !notificationManager.canDisplayBubbles()
                && !hasRequestedBubblePermissions()
                && (mBubblePrompt == null || !mBubblePrompt.isShownOrQueued())) {
            showBubblePrompt();
        }
    }

    /**
     * Asks for bubbles in a snackbar until the user answers it: Enable opens the setting, and a
     * swipe either way turns the offer down. Both are remembered, so it doesn't come back. While it
     * shows, the list leaves room for it so the last conversation can scroll above it.
     */
    @RequiresApi(30)
    private void showBubblePrompt() {
        Snackbar prompt = Snackbar.make(findViewById(R.id.list), R.string.error_bubble_permissions_not_granted,
                Snackbar.LENGTH_INDEFINITE);
        MessagingTheme theme = messagingTheme();
        if (theme != null) {
            prompt.setBackgroundTint(theme.color("surface"));
            prompt.setTextColor(theme.color("text"));
            prompt.setActionTextColor(theme.color("onAccent"));
        }
        View promptView = prompt.getView();
        View.OnLayoutChangeListener overlap = (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                updateInboxBottomOverlap();
        // A snackbar only goes from start to end by default, which a swipe the other way can't tell.
        BaseTransientBottomBar.Behavior swipe = new BubblePromptSwipeBehavior();
        prompt.setAction(R.string.error_bubble_permissions_resolve, v -> {
            markHasRequestedBubblePermissions();
            startActivityForResult(
                    new Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()),
                    REQUEST_CODE_BUBBLE_NOTIFICATIONS);
        });
        prompt.setBehavior(swipe);
        prompt.addCallback(new Snackbar.Callback() {
            @Override
            public void onDismissed(Snackbar dismissed, int event) {
                if (event == DISMISS_EVENT_SWIPE) {
                    markHasRequestedBubblePermissions();
                }
                promptView.removeOnLayoutChangeListener(overlap);
                if (mBubblePrompt == dismissed) {
                    mBubblePrompt = null;
                }
                updateInboxBottomOverlap();
            }
        });
        promptView.addOnLayoutChangeListener(overlap);
        mBubblePrompt = prompt;
        prompt.show();
    }

    private static final class BubblePromptSwipeBehavior extends BaseTransientBottomBar.Behavior {
        private static final float DISMISS_FRACTION = 0.5f;
        private int startLeft;
        private boolean armed;

        BubblePromptSwipeBehavior() {
            setSwipeDirection(SwipeDismissBehavior.SWIPE_DIRECTION_ANY);
            setDragDismissDistance(DISMISS_FRACTION);
        }

        @Override
        public boolean onInterceptTouchEvent(@NonNull CoordinatorLayout parent, @NonNull View child,
                @NonNull MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                startLeft = child.getLeft();
                armed = false;
            }
            return super.onInterceptTouchEvent(parent, child, event);
        }

        @Override
        public boolean onTouchEvent(@NonNull CoordinatorLayout parent, @NonNull View child,
                @NonNull MotionEvent event) {
            boolean handled = super.onTouchEvent(parent, child, event);
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE && getDragState() == STATE_DRAGGING) {
                boolean pastThreshold = Math.abs(child.getLeft() - startLeft)
                        >= Math.round(child.getWidth() * DISMISS_FRACTION);
                if (pastThreshold && !armed) {
                    ViewCompat.performHapticFeedback(child, HapticFeedbackConstantsCompat.GESTURE_THRESHOLD_ACTIVATE);
                }
                armed = pastThreshold;
            }
            return handled;
        }
    }

    /** Lets the last row scroll above the floating button, including when it sits above the prompt. */
    private void updateInboxBottomOverlap() {
        int overlap = 0;
        if (mBubblePrompt != null && mBubblePrompt.getView().isLaidOut()) {
            View navigationBarSpace = findViewById(R.id.navigation_bar_space);
            overlap = Math.max(0, navigationBarSpace.getTop() - mBubblePrompt.getView().getTop());
        }
        if (mFab.getVisibility() == View.VISIBLE && mFab.isEnabled() && mFab.getHeight() > 0) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) mFab.getLayoutParams();
            overlap += mFab.getHeight() + params.bottomMargin;
        }
        SystemBars.setBottomOverlap(mRecyclerView, overlap);
    }

    @Override
    protected void onDestroy() {
        cancelFilter();
        mInboxWorker.shutdownNow();
        mManager.unregisterObserver(mMessageObserver);
        if (mAdapter != null) {
            mAdapter.destroy();
            mAdapter = null;
        }
        super.onDestroy();
    }

    @SuppressLint("InlinedApi")
    private void loadThreads() {
        // The default SMS role or the permissions may have been granted outside the app.
        findViewById(R.id.layout_default_sms).setVisibility(View.GONE);
        findViewById(R.id.layout_permissions).setVisibility(View.GONE);

        // The list is built once. The observer keeps it current, so returning from a conversation
        // keeps its scroll position instead of stacking another adapter and set of decorations.
        boolean newAdapter = mAdapter == null;
        if (newAdapter) {
            mManager.registerObserver(mMessageObserver);
            mThreads = mManager.getThreadCursor();
            mAdapter = new ThreadAdapter(this, mThreads);
            mAdapter.setHasStableIds(true);
            mHeaders = new HeadersDecoration(mAdapter);
            mRecyclerView.addItemDecoration(mHeaders);
            mRecyclerView.addItemDecoration(new ThreadsItemDecoration(this, R.drawable.list_divider));
            mRecyclerView.setAdapter(mAdapter);
            updateShortcuts();
        }

        boolean regainedAccess = !mFab.isEnabled();
        setComposeAvailable(true);
        if (!newAdapter && regainedAccess) {
            mMessageObserver.notifyDataChanged();
        } else if (newAdapter || mInboxFilter == InboxFilter.PERSONAL
                || mFolder != Folder.INBOX || mOrganization.hasSavedState()) {
            refreshFilter(newAdapter);
        } else {
            updateEmptyState();
        }
    }

    private void setComposeAvailable(boolean available) {
        boolean changed = mFab.isEnabled() != available;
        mFab.setEnabled(available);
        if (changed) {
            invalidateOptionsMenu();
            if (available) loadInboxAvatar();
        }
        boolean inbox = available && mFolder == Folder.INBOX;
        getSupportActionBar().setDisplayShowTitleEnabled(!inbox);
        getSupportActionBar().setDisplayHomeAsUpEnabled(mFolder != Folder.INBOX);
        getSupportActionBar().setTitle(mFolder.title);
        mFolderBack.setEnabled(mFolder != Folder.INBOX);
        findViewById(R.id.inbox_search_bar).setVisibility(inbox ? View.VISIBLE : View.GONE);
        mInboxFilters.setVisibility(inbox ? View.VISIBLE : View.GONE);
        if (!available) cancelFilter();
        if (!mComposeInToolbar) {
            if (inbox) {
                mFab.show();
            } else {
                mFab.hide();
            }
        }
        updateInboxBottomOverlap();
    }

    private void updateEmptyState() {
        boolean empty = mAdapter.getItemCount() == 0;
        boolean loading = empty && mFilterJob != null;
        boolean all = mFolder == Folder.INBOX && mInboxFilter == InboxFilter.ALL;
        findViewById(R.id.inbox_filter_progress).setVisibility(loading ? View.VISIBLE : View.GONE);
        mEmptyState.setVisibility(empty && !loading ? View.VISIBLE : View.GONE);
        findViewById(R.id.inbox_empty_background).setVisibility(all ? View.VISIBLE : View.GONE);
        findViewById(R.id.empty_illustration).setVisibility(all && !mComposeInToolbar ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.empty_text)).setText(mFolder == Folder.INBOX && !all
                ? R.string.inbox_filter_empty : mFolder.empty);
        mRecyclerView.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    private void cancelFilter() {
        mFilterRequest++;
        if (mFilterJob != null) {
            mFilterJob.cancel(true);
            mFilterJob = null;
        }
        findViewById(R.id.inbox_filter_progress).setVisibility(View.GONE);
    }

    private void refreshFilter(boolean changed) {
        cancelFilter();
        InboxFilter filter = mInboxFilter;
        Folder folder = mFolder;
        if (folder == Folder.INBOX && filter == InboxFilter.ALL && !mOrganization.hasSavedState()) {
            showFilteredThreads(null, Collections.emptySet());
            return;
        }
        if (changed) mAdapter.showFilteredThreads(Collections.emptyList());
        int request = mFilterRequest;
        mFilterJob = mInboxWorker.submit(() -> {
            InboxOrganization.Result matches;
            try {
                matches = mOrganization.load(filter, folder);
            } catch (SecurityException revoked) {
                matches = new InboxOrganization.Result(Collections.emptyList(), Collections.emptySet());
            }
            if (java.lang.Thread.currentThread().isInterrupted()) return;
            InboxOrganization.Result result = matches;
            runOnUiThread(() -> {
                if (request != mFilterRequest || isDestroyed() || !mFab.isEnabled()) return;
                mFilterJob = null;
                showFilteredThreads(result.threads, result.pinned);
            });
        });
        updateEmptyState();
    }

    private void showFilteredThreads(@Nullable List<Thread> threads, Set<Long> pinned) {
        mAdapter.showFilteredThreads(threads, pinned);
        mHeaders.invalidateHeaders();
        mRecyclerView.invalidateItemDecorations();
        updateEmptyState();
    }

    private void showFolder(Folder folder) {
        if (mFolder == folder || !mFab.isEnabled()) return;
        if (mActionMode != null) mActionMode.finish();
        if (folder == Folder.INBOX && Folder.named(getIntent().getStringExtra(EXTRA_FOLDER)) != Folder.INBOX) {
            finish();
            return;
        }
        mFolder = folder;
        setComposeAvailable(true);
        invalidateOptionsMenu();
        mAppBar.setExpanded(true, false);
        mRecyclerView.scrollToPosition(0);
        refreshFilter(true);
    }

    private void setArchived(Set<Thread> threads, boolean archived, boolean offerUndo) {
        INBOX_EDITS.execute(() -> {
            boolean changed = false;
            for (Thread thread : threads) changed |= mOrganization.setArchived(thread, archived);
            boolean applied = changed;
            runOnUiThread(() -> {
                if (isDestroyed() || !mFab.isEnabled()) return;
                refreshFilter(false);
                if (!applied) {
                    Snackbar.make(mRecyclerView, R.string.inbox_change_unavailable, Snackbar.LENGTH_SHORT).show();
                } else if (offerUndo) {
                    Snackbar.make(mRecyclerView, archived ? R.string.inbox_conversation_archived
                                    : R.string.inbox_conversation_restored, Snackbar.LENGTH_LONG)
                            .setAction(R.string.inbox_undo, view -> setArchived(threads, !archived, false))
                            .show();
                }
            });
        });
    }

    private void setPinned(Thread thread, boolean pinned) {
        INBOX_EDITS.execute(() -> {
            boolean saved = mOrganization.setPinned(thread, pinned);
            runOnUiThread(() -> {
                if (isDestroyed() || !mFab.isEnabled()) return;
                refreshFilter(false);
                if (!saved) {
                    Snackbar.make(mRecyclerView, getString(R.string.inbox_pin_unavailable,
                            ConversationState.MAX_PINNED), Snackbar.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void deleteThreads(Set<Thread> threads) {
        INBOX_EDITS.execute(() -> {
            for (Thread thread : threads) mOrganization.remove(thread);
            mManager.delete(threads.toArray(new Thread[0]));
        });
        List<String> shortcutIds = new ArrayList<>();
        for (Thread thread : threads) {
            Drafts.remove(MainActivity.this, thread.getId());
            MessagingTheme.chooseConversation(MainActivity.this, thread.getIdAsLong(), "");
            ColorUtils.clearPreset(MainActivity.this, thread.getIdAsLong());
            shortcutIds.add(thread.getId());
        }
        ShortcutManagerCompat.removeLongLivedShortcuts(MainActivity.this, shortcutIds);
    }

    private void confirmDelete(Thread thread) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.inbox_delete_conversation)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.action_remove, (dialog, which) ->
                        deleteThreads(Collections.singleton(thread)))
                .show();
    }

    private void onConversationSwiped(Thread thread, InboxSwipe.Action action, int position) {
        if (action == InboxSwipe.Action.ARCHIVE) {
            setArchived(Collections.singleton(thread), mFolder == Folder.INBOX, true);
            return;
        }
        if (position != RecyclerView.NO_POSITION) mAdapter.notifyItemChanged(position);
        if (action == InboxSwipe.Action.DELETE) confirmDelete(thread);
        else if (action == InboxSwipe.Action.MARK_READ) {
            mManager.markAsRead(thread);
            MessageBasedNotificationManager.from(this).cancelThread(thread.getId());
        }
    }

    private void loadInboxAvatar() {
        mInboxWorker.execute(() -> {
            ProfileDrawable avatar;
            try {
                Contact self = mManager.getSelf();
                if (self.getIdAsLong() < 0 && self.getSimRecordUri() == null) return;
                avatar = new ProfileDrawable(this, self);
            } catch (SecurityException revoked) {
                return;
            }
            runOnUiThread(() -> {
                if (isDestroyed() || !mFab.isEnabled()) return;
                ImageButton button = findViewById(R.id.inbox_avatar);
                button.setImageTintList(null);
                button.setImageDrawable(avatar);
            });
        });
    }

    private void updateToolbarScroll() {
        boolean collapsible = mFab.isEnabled() && !mComposeInToolbar && mActionMode == null
                && mRecyclerView.getVisibility() == View.VISIBLE && rowsOverflowExpandedViewport();
        AppBarLayout.LayoutParams params = (AppBarLayout.LayoutParams) mToolbar.getLayoutParams();
        int flags = collapsible ? TOOLBAR_SCROLL_FLAGS : 0;
        if (params.getScrollFlags() == flags) return;

        params.setScrollFlags(flags);
        mToolbar.setLayoutParams(params);
        if (!collapsible) mAppBar.setExpanded(true, false);
    }

    private boolean rowsOverflowExpandedViewport() {
        RecyclerView.LayoutManager layout = mRecyclerView.getLayoutManager();
        if (layout.getChildCount() == 0 || layout.getItemCount() == 0) return false;

        View first = layout.findViewByPosition(0);
        View last = layout.findViewByPosition(layout.getItemCount() - 1);
        if (first == null || last == null) return true;

        Rect bounds = new Rect();
        layout.getDecoratedBoundsWithMargins(first, bounds);
        int top = bounds.top;
        layout.getDecoratedBoundsWithMargins(last, bounds);
        int rowsHeight = bounds.bottom - top + mRecyclerView.getPaddingTop() + mRecyclerView.getPaddingBottom();
        // The scrolling view's measured height includes the space released as the bar collapses.
        int expandedViewport = mRecyclerView.getHeight() - mAppBar.getTotalScrollRange();
        return rowsHeight > expandedViewport;
    }

    private void defaultSmsNotGranted() {
        final View errorBox = findViewById(R.id.layout_default_sms);
        errorBox.setVisibility(View.VISIBLE);

        Button button = errorBox.findViewById(R.id.request_default_sms);
        button.setOnClickListener(v -> {
            errorBox.setVisibility(View.GONE);
            startActivityForResult(Telephony.Sms.Intents.requestDefault(this), REQUEST_CODE_DEFAULT_SMS);
        });

        AppBarLayout.LayoutParams params = (AppBarLayout.LayoutParams) mToolbar.getLayoutParams();
        params.setScrollFlags(0);
        mToolbar.setLayoutParams(params);

        // Nothing can be sent until then, so there's no button to start a conversation.
        setComposeAvailable(false);
        mRecyclerView.setVisibility(View.GONE);
        mEmptyState.setVisibility(View.GONE);
    }

    private void requiredPermissionsNotGranted() {
        final View errorBox = findViewById(R.id.layout_permissions);
        errorBox.setVisibility(View.VISIBLE);

        Button button = errorBox.findViewById(R.id.request_permissions);
        button.setOnClickListener(v -> {
            errorBox.setVisibility(View.GONE);
            ActivityCompat.requestPermissions(this, ArrayUtils.concat(REQUIRED_PERMISSIONS, OPTIONAL_PERMISSIONS), REQUEST_CODE_REQUIRED_PERMISSIONS);
        });

        AppBarLayout.LayoutParams params = (AppBarLayout.LayoutParams) mToolbar.getLayoutParams();
        params.setScrollFlags(0);
        mToolbar.setLayoutParams(params);

        setComposeAvailable(false);
        mRecyclerView.setVisibility(View.GONE);
        mEmptyState.setVisibility(View.GONE);
    }

    @Override
    public void onProfileClicked(Thread thread) {
        if (mActionMode == null) {
            mActionMode = startSupportActionMode(mActionModeCallback);
        }
        toggleSelection(thread);
    }

    @Override
    public void onAttachmentClicked(Thread thread) {
        Text text = thread.getLatestMessage();
        if (text.getAttachment() != null) {
            Intent i = new Intent(getBaseContext(), MediaActivity.class);
            i.putExtra(MediaActivity.EXTRA_ATTACHMENT, text.getAttachment());
            startActivity(i);
        }
    }

    @Override
    public void onItemClicked(Thread thread) {
        if (mActionMode != null) {
            toggleSelection(thread);
        } else {
            Intent i = new Intent(getBaseContext(), MessageActivity.class);
            i.putExtra(MessageActivity.EXTRA_THREAD, thread);
            if (mPanes.isSplit()) {
                i.putExtra(MessageActivity.EXTRA_INBOX_SCROLL, mRecyclerView.getLayoutManager().onSaveInstanceState());
            }
            openConversation.launch(i);
        }
    }

    @Override
    public boolean onItemLongClicked(Thread thread) {
        if (mActionMode == null) {
            mActionMode = startSupportActionMode(mActionModeCallback);
        }
        toggleSelection(thread);

        return true;
    }

    private void toggleSelection(Thread thread) {
        mAdapter.toggleSelection(thread);
        int count = mAdapter.getSelectedItemCount();

        if (count == 0) {
            mActionMode.finish();
        } else {
            mActionMode.setTitle(getString(R.string.title_selection, count));
            mActionMode.invalidate();

            if (mActionBarCollapsed) {
                mRecyclerView.scrollBy(0, mToolbar.getHeight());
            }
        }
    }

    /**
     * Colours the band under the app bar, and the corners of the sheet beside it, to match the bar
     * above: the teal, or the selection bar's surface while conversations are selected.
     */
    private void setBandColor(@ColorRes int color) {
        int band = messagingTheme() == null ? ContextCompat.getColor(this, color)
                : messagingTheme().color(color == R.color.inbox_band ? "primary" : "surface");
        findViewById(R.id.band).setBackgroundColor(band);
        findViewById(R.id.coordinator).setBackgroundColor(band);
    }

    private class ActionModeCallback implements ActionMode.Callback {

        @Override
        public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            mode.getMenuInflater().inflate(R.menu.selected_menu, menu);
            if (messagingTheme() == null) SystemBars.setActionModeShowing(getWindow(), true);
            setBandColor(R.color.scheme_surface_container);
            return true;
        }

        @SuppressLint("WrongConstant")
        @Override
        public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            AppBarLayout.LayoutParams params = (AppBarLayout.LayoutParams) mToolbar.getLayoutParams();
            params.setScrollFlags(0);
            mToolbar.setLayoutParams(params);
            mRecyclerView.setNestedScrollingEnabled(false);
            Set<Thread> selected = mAdapter.getSelectedItems();
            boolean single = selected.size() == 1;
            MenuItem pin = menu.findItem(R.id.menu_pin);
            pin.setVisible(mFolder == Folder.INBOX && single);
            if (single) pin.setTitle(mAdapter.isPinned(selected.iterator().next())
                    ? R.string.inbox_unpin : R.string.inbox_pin);
            menu.findItem(R.id.menu_archive).setVisible(mFolder != Folder.SPAM)
                    .setTitle(mFolder == Folder.ARCHIVE ? R.string.inbox_unarchive : R.string.inbox_archive);
            menu.findItem(R.id.menu_spam).setVisible(single)
                    .setTitle(mFolder == Folder.SPAM ? R.string.spam_not_spam : R.string.spam_actions);
            return true;
        }

        @Override
        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            Set<Thread> threads = new HashSet<>(mAdapter.getSelectedItems());
            int id = item.getItemId();
            if (id == R.id.menu_remove) deleteThreads(threads);
            else if (id == R.id.menu_archive) setArchived(threads, mFolder == Folder.INBOX, true);
            else if (id == R.id.menu_spam && threads.size() == 1) {
                SpamActions.show(MainActivity.this, mManager, mOrganization, threads.iterator().next(),
                        () -> refreshFilter(false));
            }
            else if (id == R.id.menu_pin && threads.size() == 1) {
                Thread thread = threads.iterator().next();
                setPinned(thread, !mAdapter.isPinned(thread));
            } else return false;
            mode.finish();
            return true;
        }

        @Override
        public void onDestroyActionMode(ActionMode mode) {
            mode.finish();
            mAdapter.clearSelection();
            mActionMode = null;
            if (messagingTheme() == null) SystemBars.setActionModeShowing(getWindow(), false);
            setBandColor(R.color.inbox_band);
            mRecyclerView.setNestedScrollingEnabled(true);
            updateToolbarScroll();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate the menu; this adds items to the action bar if it is present.
        getMenuInflater().inflate(R.menu.menu_main, menu);
        boolean inbox = mFab.isEnabled() && mFolder == Folder.INBOX;
        menu.findItem(R.id.action_compose).setVisible(inbox && mComposeInToolbar);
        menu.findItem(R.id.action_archive).setVisible(inbox);
        menu.findItem(R.id.action_spam).setVisible(inbox);
        menu.findItem(R.id.action_starred_messages).setVisible(inbox);
        menu.findItem(R.id.action_settings).setVisible(!mFab.isEnabled());
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == R.id.action_archive || id == R.id.action_spam || (id == android.R.id.home && mFolder != Folder.INBOX)) {
            showFolder(id == R.id.action_archive ? Folder.ARCHIVE : id == R.id.action_spam ? Folder.SPAM : Folder.INBOX);
            return true;
        }
        if (id == R.id.action_starred_messages) {
            startActivity(new Intent(this, MessageSearchActivity.class)
                    .putExtra(MessageSearchActivity.EXTRA_STARRED, true));
            return true;
        }
        if (id == R.id.action_settings) {
            openSettings();
            return true;
        }
        if (id == R.id.action_compose && mFab.isEnabled()) {
            startActivity(new Intent(this, ComposeActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    @SuppressLint("MissingPermission")
    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CODE_REQUIRED_PERMISSIONS) {
            if (hasPermissions(this, REQUIRED_PERMISSIONS)) {
                loadThreads();
            } else {
                requiredPermissionsNotGranted();
            }
        }
    }

    /**
     * Set a flag so that we don't ask for permissions every time we're launched
     * */
    private void markHasRequestedPermissions() {
        SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_REQUEST_PERMISSIONS_FLAG, true).apply();
    }

    /**
     * Returns true if we've already asked for permissions
     * */
    private boolean hasRequestedPermissions() {
        boolean shouldShowRationale = false;
        for (String permission : REQUIRED_PERMISSIONS) {
            shouldShowRationale = shouldShowRationale || ActivityCompat.shouldShowRequestPermissionRationale(this, permission);
        }
        SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
        return shouldShowRationale || prefs.getBoolean(KEY_REQUEST_PERMISSIONS_FLAG, false);
    }

    /**
     * Set a flag so that we don't ask for bubble permissions every time we're launched
     * */
    private void markHasRequestedBubblePermissions() {
        SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_REQUEST_BUBBLE_PERMISSIONS_FLAG, true).apply();
    }

    /**
     * Returns true if we've already asked for bubble permissions
     * */
    private boolean hasRequestedBubblePermissions() {
        SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_REQUEST_BUBBLE_PERMISSIONS_FLAG, false);
    }

    @SuppressLint("InlinedApi")
    private void updateShortcuts() {
        if (Build.VERSION.SDK_INT < 25) {
            return;
        }

        List<ShortcutInfoCompat> shortcutInfo = new ArrayList<>();
        for (Thread thread : getRecentThreads()) {
            if (thread.getLatestMessage() != null) {
                shortcutInfo.add(ShortcutUtils.createShortcutInfo(this, thread.getLatestMessage()));
            }
        }
        ShortcutUtils.publish(this, shortcutInfo);
    }

    @SuppressLint("InlinedApi")
    private List<Thread> getRecentThreads() {
        List<Thread> recentThreads = new ArrayList<>(FetchChooserTargetService.SIZE);
        if (mThreads.moveToFirst()) {
            do {
                Thread thread = mThreads.getThread();
                // A conversation whose newest message can't be read has no one to share with.
                if (thread.getLatestMessage() == null
                        || mManager.getMembersExceptMe(thread.getLatestMessage()).get().isEmpty()) {
                    continue;
                }
                recentThreads.add(thread);
            } while (mThreads.moveToNext() && recentThreads.size() < FetchChooserTargetService.SIZE);
        }
        return recentThreads;
    }
}
