package com.xlythe.sms.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import android.content.Context;
import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.time.Duration;
import java.util.Collections;

import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
public class ContactColorsTest {
    // The application whose provider is read.
    private final Context context = RuntimeEnvironment.getApplication();

    // The telephony provider's addresses and threads.
    private FakeThreadsProvider provider;

    @Before
    public void setUp() {
        ContactColors.clearCache();
        provider = FakeThreadsProvider.install(context);
    }

    @Test
    public void aContactWithAConversationGetsItsColour() {
        provider.address(7, "+15550100142").thread(20, 7);

        assertEquals(ColorUtils.behindWhite(ColorUtils.getColor(20)), ContactColors.get(context, "(555) 010-0142"));
        assertEquals(Collections.emptyList(), provider.created);
    }

    @Test
    public void anAddressWithoutAConversationGetsAStableColourAndNoConversation() {
        int color = ContactColors.get(context, "+1 555-010-0199");

        assertEquals(ColorUtils.getColor(ContactColors.fallbackKey("+1 555-010-0199")), color);
        assertNotEquals(ColorUtils.getColor(-1), color);
        assertEquals(Collections.emptyList(), provider.created);
    }

    @Test
    public void aGroupMemberWithoutAConversationOfTheirOwnGetsTheFallback() {
        // Seen in a group, so the address is stored, but no one-to-one thread exists.
        provider.address(7, "+15550100142").address(8, "+15550100143").thread(30, 7, 8);

        assertEquals(-1, ContactColors.findThreadId(context, "+15550100142"));
        assertEquals(ColorUtils.getColor(ContactColors.fallbackKey("+15550100142")),
                ContactColors.get(context, "+15550100142"));
    }

    @Test
    public void theSameNumberWrittenTwoWaysGetsOneFallbackColour() {
        assertEquals(ContactColors.fallbackKey("+1 (555) 010-0199"), ContactColors.fallbackKey("5550100199"));
        assertNotEquals(ContactColors.fallbackKey("5550100199"), ContactColors.fallbackKey("5550100198"));
    }

    @Test
    public void emailAddressesMatchWhateverTheirCase() {
        provider.address(3, "Ana@Example.com").thread(4, 3);

        assertEquals(ColorUtils.behindWhite(ColorUtils.getColor(4)), ContactColors.get(context, "ana@example.com"));
        assertEquals(ContactColors.fallbackKey("ANA@example.com"), ContactColors.fallbackKey("ana@example.com"));
    }

    @Test
    public void shortCodesFallBackToAHashOfTheAddress() {
        assertEquals("72345".hashCode() & 0x7fffffffL, ContactColors.fallbackKey("72345"));
    }

    @Test
    public void aMissIsRememberedForAWhileThenLookedUpAgain() {
        int fallback = ContactColors.get(context, "+15550100150");
        provider.address(9, "+15550100150").thread(40, 9);
        int queries = provider.queries.size();

        // A list rebinding its avatars doesn't query again straight away.
        assertEquals(fallback, ContactColors.get(context, "+15550100150"));
        assertEquals(queries, provider.queries.size());

        // Once the conversation has had time to start, the avatar takes its colour.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ContactColors.NO_THREAD_RECHECK_MS));
        assertEquals(ColorUtils.behindWhite(ColorUtils.getColor(40)), ContactColors.get(context, "+15550100150"));
    }

    @Test
    public void aFoundColourIsNotLookedUpAgain() {
        provider.address(7, "+15550100142").thread(20, 7);
        ContactColors.get(context, "+15550100142");
        int queries = provider.queries.size();

        assertEquals(ColorUtils.behindWhite(ColorUtils.getColor(20)), ContactColors.get(context, "+15550100142"));
        assertEquals(queries, provider.queries.size());
    }

    @Test
    public void changingTheConversationColourChangesItsCachedContactAvatar() {
        String address = "+15550100142";
        provider.address(7, address).thread(20, 7);
        assertEquals(ColorUtils.behindWhite(ColorUtils.getColor(20)), ContactColors.get(context, address));
        int queries = provider.queries.size();

        ColorUtils.setPreset(context, 20, 6);
        try {
            assertEquals(ColorUtils.behindWhite(ColorUtils.getColor(6)), ContactColors.get(context, address));
            assertEquals(queries, provider.queries.size());
        } finally {
            ColorUtils.clearPreset(context, 20);
        }
        assertEquals(ColorUtils.behindWhite(ColorUtils.getColor(20)), ContactColors.get(context, address));
    }

    @Test
    public void aProviderThatRefusesTheLookupGivesTheFallback() {
        provider.refusal = new SecurityException("no access to canonical addresses");

        assertEquals(-1, ContactColors.findThreadId(context, "+15550100160"));
        assertEquals(ColorUtils.getColor(ContactColors.fallbackKey("+15550100160")),
                ContactColors.get(context, "+15550100160"));
    }

    @Test
    public void aContactWithoutAnAddressIsGrey() {
        assertEquals(ColorUtils.getColor(-1), ContactColors.get(context, null));
        assertEquals(ColorUtils.getColor(-1), ContactColors.get(context, ""));
        assertEquals(Collections.emptyList(), provider.queries);
    }
}
