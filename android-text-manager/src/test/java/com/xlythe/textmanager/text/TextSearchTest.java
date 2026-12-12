package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29, manifest = Config.NONE)
public class TextSearchTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private SQLiteDatabase db;

    @Before
    public void setUp() {
        db = SQLiteDatabase.create(null);
        db.execSQL("CREATE TABLE sms (_id INTEGER, thread_id INTEGER, date INTEGER, address TEXT,"
                + " body TEXT, type INTEGER, status INTEGER, sub_id INTEGER)");
        db.execSQL("CREATE TABLE pdu (_id INTEGER, thread_id INTEGER, date INTEGER, msg_box INTEGER,"
                + " st INTEGER, sub_id INTEGER)");
        db.execSQL("CREATE TABLE part (_id INTEGER, mid INTEGER, ct TEXT, text TEXT)");
        register("sms");
        register("mms");
    }

    @After
    public void tearDown() {
        db.close();
    }

    @Test
    public void matchesEveryMessageInAThreadAndKeepsSmsAndMmsIdsSeparate() {
        sms(7, 29_000, "The Lake trip is tomorrow.", 1);
        sms(6, 22_000, "Meet at the lake.", 2);
        sms(5, 31_000, "Lake draft", 3);
        db.execSQL("INSERT INTO pdu VALUES (7, 44, 30, 1, 0, 4)");
        db.execSQL("INSERT INTO pdu VALUES (8, 44, 32, 3, 0, 4)");
        db.execSQL("INSERT INTO pdu VALUES (9, 44, 35, 1, 0, 4)");
        part(1, 7, "text/plain", "Lake map");
        part(2, 7, "text/html", "<b>Lake notes</b>");
        part(3, 7, "image/jpeg", null);
        part(4, 8, "text/plain", "Lake draft");
        part(5, 9, "application/smil", "Lake slideshow markup");

        List<Text> found = TextSearch.find(context.getContentResolver(), " LAKE ");

        assertEquals(3, found.size());
        assertTrue(found.get(0).isMms());
        assertEquals(7L, found.get(0).getIdAsLong());
        assertEquals(30_000L, found.get(0).getTimestamp());
        assertEquals("Lake map\n<b>Lake notes</b>", found.get(0).getBody());
        assertEquals(1, found.get(0).getAttachments().size());
        assertFalse(found.get(1).isMms());
        assertEquals(7L, found.get(1).getIdAsLong());
        assertEquals(6L, found.get(2).getIdAsLong());
    }

    @Test
    public void wildcardsAndQuotesAreLiteralInSmsAndMmsSearch() {
        String query = "50%_\\'off";
        sms(1, 6_000, "Offer 50XYZ\\'off", 1);
        sms(2, 7_000, "Save " + query + " today", 1);
        db.execSQL("INSERT INTO pdu VALUES (3, 44, 8, 1, 0, 4)");
        part(1, 3, "text/plain", "Save " + query + " tomorrow");

        List<Text> found = TextSearch.find(context.getContentResolver(), query);

        assertEquals(2, found.size());
        assertEquals(3L, found.get(0).getIdAsLong());
        assertEquals(2L, found.get(1).getIdAsLong());
        assertTrue(TextSearch.find(context.getContentResolver(), "   ").isEmpty());
    }

    private void sms(long id, long time, String body, int box) {
        db.execSQL("INSERT INTO sms VALUES (?, 44, ?, '2025550191', ?, ?, 0, 1)",
                new Object[] {id, time, body, box});
    }

    private void part(long id, long mmsId, String kind, String body) {
        db.execSQL("INSERT INTO part VALUES (?, ?, ?, ?)", new Object[] {id, mmsId, kind, body});
    }

    private void register(String authority) {
        ContentProvider provider = new Provider(db);
        ProviderInfo info = new ProviderInfo();
        info.authority = authority;
        provider.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal(authority, provider);
    }

    private static final class Provider extends ContentProvider {
        private final SQLiteDatabase db;

        Provider(SQLiteDatabase db) {
            this.db = db;
        }

        @Override
        public Cursor query(Uri uri, String[] columns, String selection, String[] args, String order) {
            String table = "sms".equals(uri.getAuthority()) ? "sms"
                    : "part".equals(uri.getLastPathSegment()) ? "part" : "pdu";
            return db.query(table, columns, selection, args, null, null, order);
        }

        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return null; }
        @Override public Uri insert(Uri uri, ContentValues values) { return null; }
        @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
    }
}
