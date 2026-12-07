package com.xlythe.sms.util;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import org.robolectric.shadows.ShadowContentResolver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stands in for the telephony provider's {@code mms-sms} tables. Like the real provider, asking it
 * for a thread id ({@code mms-sms/threadID}) creates a conversation when there is none.
 */
public final class FakeThreadsProvider extends ContentProvider {
    // Stored addresses: canonical id to address.
    private final Map<Long, String> addresses = new LinkedHashMap<>();
    // Threads: space-separated canonical ids to thread id.
    private final Map<String, Long> threads = new LinkedHashMap<>();
    // The path of every query, in order.
    public final List<String> queries = new ArrayList<>();
    // Addresses that got a new conversation because someone asked for their thread id.
    public final List<String> created = new ArrayList<>();
    // When set, every query throws this, as a provider that refuses the caller would.
    public RuntimeException refusal;

    /** Registers a new provider for the {@code mms-sms} authority and returns it. */
    public static FakeThreadsProvider install(Context context) {
        FakeThreadsProvider provider = new FakeThreadsProvider();
        ProviderInfo info = new ProviderInfo();
        info.authority = "mms-sms";
        provider.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal("mms-sms", provider);
        return provider;
    }

    /** Stores an address under a canonical id. */
    public FakeThreadsProvider address(long id, String address) {
        addresses.put(id, address);
        return this;
    }

    /** Stores a thread with these canonical ids as its recipients. */
    public FakeThreadsProvider thread(long threadId, long... recipients) {
        StringBuilder ids = new StringBuilder();
        for (long recipient : recipients) {
            if (ids.length() > 0) ids.append(' ');
            ids.append(recipient);
        }
        threads.put(ids.toString(), threadId);
        return this;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        queries.add(uri.getPath());
        if (refusal != null) throw refusal;
        if ("/threadID".equals(uri.getPath())) {
            String recipient = uri.getQueryParameter("recipient");
            long id = addresses.size() + 1;
            addresses.put(id, recipient);
            long threadId = threads.size() + 100;
            threads.put(Long.toString(id), threadId);
            created.add(recipient);
            return single(threadId);
        }
        if ("/canonical-addresses".equals(uri.getPath())) {
            MatrixCursor cursor = new MatrixCursor(new String[] {"_id", "address"});
            for (Map.Entry<Long, String> row : addresses.entrySet()) {
                cursor.addRow(new Object[] {row.getKey(), row.getValue()});
            }
            return cursor;
        }
        if ("/conversations".equals(uri.getPath()) && "true".equals(uri.getQueryParameter("simple"))) {
            MatrixCursor cursor = new MatrixCursor(new String[] {"_id"});
            List<String> wanted = args == null ? new ArrayList<>() : Arrays.asList(args);
            for (Map.Entry<String, Long> row : threads.entrySet()) {
                if (wanted.contains(row.getKey())) cursor.addRow(new Object[] {row.getValue()});
            }
            return cursor;
        }
        return new MatrixCursor(new String[] {"_id"});
    }

    private static Cursor single(long id) {
        MatrixCursor cursor = new MatrixCursor(new String[] {"_id"});
        cursor.addRow(new Object[] {id});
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
        return 0;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }
}
