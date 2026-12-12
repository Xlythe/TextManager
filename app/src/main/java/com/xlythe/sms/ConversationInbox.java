package com.xlythe.sms;

import android.content.Intent;
import android.os.Parcelable;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.core.util.Consumer;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.adapter.ThreadAdapter;
import com.xlythe.sms.decoration.HeadersDecoration;
import com.xlythe.sms.decoration.ThreadsItemDecoration;
import com.xlythe.sms.util.PermissionUtils;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.textmanager.MessageObserver;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;

import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** The thread list alongside an open conversation. */
final class ConversationInbox extends LinearLayout implements DefaultLifecycleObserver, ThreadAdapter.OnClickListener {
    private final MessageActivity activity;
    private final RecyclerView list;
    private final LinearLayoutManager layout;
    private final TextManager manager;
    private final InboxOrganization organization;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    @Nullable private Future<?> job;
    private int refreshId;
    private final Consumer<Thread> openThread;
    @Nullable private ThreadAdapter adapter;
    @Nullable private HeadersDecoration headers;
    @Nullable private String activeThread;
    private final MessageObserver observer = new MessageObserver() {
        @Override
        public void notifyDataChanged() {
            refresh();
        }
    };

    ConversationInbox(MessageActivity activity, Consumer<Thread> openThread) {
        super(activity);
        this.activity = activity;
        this.openThread = openThread;
        manager = TextManager.getInstance(activity);
        organization = new InboxOrganization(activity, manager);
        setOrientation(VERTICAL);
        setBackgroundResource(R.color.scheme_surface);
        View.inflate(activity, R.layout.inbox_pane, this);
        SystemBars.fill(findViewById(R.id.inbox_status_bar), Gravity.TOP);
        Toolbar toolbar = findViewById(R.id.inbox_pane_toolbar);
        toolbar.getMenu().add(R.string.start_conversation)
                .setIcon(R.drawable.ic_message)
                .setOnMenuItemClickListener(item -> {
                    activity.startActivity(new Intent(activity, ComposeActivity.class));
                    return true;
                })
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        addFolder(toolbar, InboxOrganization.Folder.ARCHIVE);
        addFolder(toolbar, InboxOrganization.Folder.SPAM);
        list = findViewById(R.id.inbox_pane_list);
        layout = new LinearLayoutManager(activity);
        list.setLayoutManager(layout);
        list.addItemDecoration(new ThreadsItemDecoration(activity, R.drawable.list_divider));
        SystemBars.padRows(list, () -> {
            if (headers != null) headers.invalidateHeaders();
        });
        activity.getLifecycle().addObserver(this);
        ConversationState.get(activity).receivedWhileArchived().observe(activity, thread -> refresh());
    }

    private void addFolder(Toolbar toolbar, InboxOrganization.Folder folder) {
        toolbar.getMenu().add(folder.title).setOnMenuItemClickListener(item -> {
            activity.startActivity(new Intent(activity, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_FOLDER, folder.name()));
            return true;
        }).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
    }

    void showThread(String thread, @Nullable Parcelable scroll) {
        activeThread = thread;
        if (scroll != null) layout.onRestoreInstanceState(scroll);
        if (adapter != null) adapter.setCurrentThread(thread);
    }

    @Nullable Parcelable scrollState() {
        return layout.onSaveInstanceState();
    }

    @Override
    public void onStart(LifecycleOwner owner) {
        if (!manager.isDefaultSmsPackage()
                || !PermissionUtils.hasPermissions(activity, MainActivity.REQUIRED_PERMISSIONS)) {
            return;
        }
        if (adapter == null) {
            adapter = new ThreadAdapter(activity, manager.getThreadCursor(), this);
            adapter.setHasStableIds(true);
            adapter.setCurrentThread(activeThread);
            headers = new HeadersDecoration(adapter);
            list.addItemDecoration(headers);
            list.setAdapter(adapter);
            applyOrganization();
        } else {
            refresh();
        }
        manager.registerObserver(observer);
    }

    @Override
    public void onStop(LifecycleOwner owner) {
        manager.unregisterObserver(observer);
        refreshId++;
        if (job != null) job.cancel(true);
    }

    @Override
    public void onDestroy(LifecycleOwner owner) {
        worker.shutdownNow();
        if (adapter != null) {
            list.setAdapter(null);
            adapter.destroy();
            adapter = null;
        }
    }

    void refresh() {
        if (adapter == null) return;
        adapter.swapCursor(manager.getThreadCursor());
        applyOrganization();
    }

    private void applyOrganization() {
        int request = ++refreshId;
        if (job != null) job.cancel(true);
        if (!organization.hasSavedState()) {
            adapter.showFilteredThreads(null);
            return;
        }
        job = worker.submit(() -> {
            InboxOrganization.Result result;
            try {
                result = organization.load(InboxFilter.ALL, InboxOrganization.Folder.INBOX);
            } catch (SecurityException revoked) {
                result = new InboxOrganization.Result(Collections.emptyList(), Collections.emptySet());
            }
            InboxOrganization.Result visible = result;
            activity.runOnUiThread(() -> {
                if (adapter == null || request != refreshId) return;
                adapter.showFilteredThreads(visible.threads, visible.pinned);
                if (headers != null) headers.invalidateHeaders();
                list.invalidateItemDecorations();
            });
        });
    }

    @Override public void onItemClicked(Thread thread) {
        openThread.accept(thread);
    }

    @Override public void onProfileClicked(Thread thread) {
        openThread.accept(thread);
    }

    @Override public boolean onItemLongClicked(Thread thread) {
        return false;
    }

    @Override public void onAttachmentClicked(Thread thread) {
        Attachment attachment = thread.getLatestMessage().getAttachment();
        if (attachment != null) {
            activity.startActivity(new Intent(activity, MediaActivity.class)
                    .putExtra(MediaActivity.EXTRA_ATTACHMENT, attachment));
        }
    }
}
