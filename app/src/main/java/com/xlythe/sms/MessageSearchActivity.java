package com.xlythe.sms;

import android.Manifest;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import com.xlythe.sms.adapter.MessageAdapter;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.util.Utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.xlythe.sms.util.PermissionUtils.hasPermissions;

public final class MessageSearchActivity extends ThemedMessagingActivity {
    static final String EXTRA_STARRED = "show_starred_messages";
    private static final long SEARCH_DELAY_MS = 200;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final SearchAdapter adapter = new SearchAdapter();
    private TextManager manager;
    private InboxOrganization organization;
    private EditText query;
    private boolean starredOnly;
    private TextView status;
    private View progress;
    private Future<?> search;
    private int revision;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!hasPermissions(this, Manifest.permission.READ_SMS)) {
            finish();
            return;
        }
        setContentView(R.layout.activity_message_search);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        getSupportActionBar().setDisplayShowTitleEnabled(false);
        toolbar.setNavigationOnClickListener(v -> finish());
        SystemBars.pad(toolbar, false);
        SystemBars.padForIme(findViewById(R.id.search_content));

        manager = TextManager.getInstance(this);
        organization = new InboxOrganization(this, manager);
        status = findViewById(R.id.search_status);
        progress = findViewById(R.id.search_progress);
        RecyclerView results = findViewById(R.id.search_results);
        results.setLayoutManager(new LinearLayoutManager(this));
        results.addItemDecoration(new DividerItemDecoration(this, DividerItemDecoration.VERTICAL));
        adapter.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        results.setAdapter(adapter);

        query = findViewById(R.id.search_query);
        starredOnly = state == null ? getIntent().getBooleanExtra(EXTRA_STARRED, false)
                : state.getBoolean(EXTRA_STARRED);
        Chip starred = findViewById(R.id.search_starred);
        starred.setChecked(starredOnly);
        updateQueryHint();
        starred.setOnCheckedChangeListener((button, checked) -> {
            starredOnly = checked;
            updateQueryHint();
            schedule(query.getText().toString().trim(), 0);
        });
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { schedule(s.toString().trim(), SEARCH_DELAY_MS); }
        });
        query.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            schedule(query.getText().toString().trim(), 0);
            WindowCompat.getInsetsController(getWindow(), query).hide(WindowInsetsCompat.Type.ime());
            return true;
        });
        if (state == null && !starredOnly) query.requestFocus();
    }

    @Override protected void onResume() {
        super.onResume();
        if (starredOnly && query != null) schedule(query.getText().toString().trim(), 0);
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle state) {
        state.putBoolean(EXTRA_STARRED, starredOnly);
        super.onSaveInstanceState(state);
    }

    private void updateQueryHint() {
        query.setHint(starredOnly ? R.string.search_starred_messages : R.string.search_messages);
    }

    private void schedule(String query, long delay) {
        int request = ++revision;
        main.removeCallbacksAndMessages(null);
        if (search != null) search.cancel(true);
        adapter.replace(Collections.emptyList());
        status.setVisibility(View.GONE);
        boolean starred = starredOnly;
        boolean canSearch = starred || !query.isEmpty();
        progress.setVisibility(canSearch ? View.VISIBLE : View.GONE);
        if (canSearch) {
            main.postDelayed(() -> search = reader.submit(() -> load(query, starred, request)), delay);
        }
    }

    private void load(String query, boolean starred, int request) {
        try {
            List<Result> matches = new ArrayList<>();
            Map<String, String> names = new HashMap<>();
            List<Text> messages = starred ? organization.starredMessages() : manager.search(query).get();
            for (Text text : messages) {
                if (Thread.currentThread().isInterrupted()) return;
                String body = text.getBody();
                if (starred && !query.isEmpty() && (body == null || find(body, query) < 0)) continue;
                String threadId = text.getThreadId();
                String name = names.get(threadId);
                if (name == null) {
                    name = Utils.join(", ", manager.getMembersExceptMe(text).get(), Contact::getDisplayName);
                    if (TextUtils.isEmpty(name)) name = getString(R.string.search_conversation);
                    names.put(threadId, name);
                }
                CharSequence excerpt = TextUtils.isEmpty(body) ? getString(R.string.search_attachment)
                        : snippet(body, query);
                matches.add(new Result(text, name, excerpt));
            }
            main.post(() -> show(request, matches, starred && query.isEmpty()
                    ? R.string.search_no_starred : R.string.search_no_messages));
        } catch (CancellationException cancelled) {
            // The search field changed while this request was running.
        } catch (RuntimeException unavailable) {
            main.post(() -> show(request, Collections.emptyList(), R.string.search_messages_unavailable));
        }
    }

    private void show(int request, List<Result> matches, int emptyLabel) {
        if (request != revision) return;
        progress.setVisibility(View.GONE);
        adapter.replace(matches);
        status.setText(emptyLabel);
        status.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void open(Text text) {
        WindowCompat.getInsetsController(getWindow(), findViewById(R.id.search_query))
                .hide(WindowInsetsCompat.Type.ime());
        long match = MessageAdapter.stableId(text.getIdAsLong(), text.isMms());
        startActivity(new Intent(this, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD_ID, text.getThreadId())
                .putExtra(MessageActivity.EXTRA_SEARCH_MATCH, match));
    }

    @Override
    protected void onDestroy() {
        revision++;
        main.removeCallbacksAndMessages(null);
        reader.shutdownNow();
        super.onDestroy();
    }

    static CharSequence snippet(String body, String query) {
        int hit = query.isEmpty() ? -1 : find(body, query);
        boolean matched = hit >= 0;
        int start = matched ? Math.max(0, hit - 30) : 0;
        int matchEnd = matched ? hit - start + query.length() : 0;
        int end = Math.min(body.length(), start + Math.max(160, matchEnd));
        // Keep the excerpt's boundaries between complete characters.
        if (start > 0 && Character.isLowSurrogate(body.charAt(start))) start--;
        if (end < body.length() && Character.isLowSurrogate(body.charAt(end))) end++;
        String prefix = start > 0 ? "…" : "";
        String excerpt = body.substring(start, end).replace('\n', ' ').replace('\r', ' ');
        SpannableString snippet = new SpannableString(prefix + excerpt + (end < body.length() ? "…" : ""));
        if (matched) {
            int spanStart = prefix.length() + hit - start;
            snippet.setSpan(new StyleSpan(Typeface.BOLD), spanStart, spanStart + query.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return snippet;
    }

    private static int find(String body, String query) {
        for (int i = 0; i <= body.length() - query.length(); i++) {
            if (body.regionMatches(true, i, query, 0, query.length())) return i;
        }
        return -1;
    }

    private static final class Result {
        final Text text;
        final String conversation;
        final CharSequence snippet;

        Result(Text text, String conversation, CharSequence snippet) {
            this.text = text;
            this.conversation = conversation;
            this.snippet = snippet;
        }
    }

    private final class SearchAdapter extends RecyclerView.Adapter<ResultHolder> {
        private List<Result> matches = Collections.emptyList();

        void replace(List<Result> results) {
            matches = results;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public ResultHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new ResultHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.list_item_search_message, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull ResultHolder holder, int position) {
            Result result = matches.get(position);
            holder.conversation.setText(result.conversation);
            holder.snippet.setText(result.snippet);
            holder.date.setText(DateUtils.getRelativeTimeSpanString(result.text.getTimestamp(),
                    System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS));
            holder.itemView.setOnClickListener(v -> open(result.text));
        }

        @Override
        public int getItemCount() {
            return matches.size();
        }
    }

    private static final class ResultHolder extends RecyclerView.ViewHolder {
        final TextView conversation;
        final TextView snippet;
        final TextView date;

        ResultHolder(View row) {
            super(row);
            conversation = row.findViewById(R.id.search_conversation);
            snippet = row.findViewById(R.id.search_snippet);
            date = row.findViewById(R.id.search_date);
        }
    }
}
