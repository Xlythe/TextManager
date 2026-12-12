package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.UUID;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class ScheduledMessageStoreTest {
    @Test public void onlyOneTriggerCanClaimADueMessage() {
        UUID id = UUID.randomUUID();
        try (ScheduledMessageStore store = new ScheduledMessageStore(RuntimeEnvironment.getApplication())) {
            store.insert(id, "7", new Text.Builder().message("Ready").build(), 100);
            assertNull(store.claim(id, 99));
            assertEquals("Ready", store.claim(id, 100).getBody());
            assertNull(store.claim(id, 101));
            assertNull(store.delete(id));
            assertTrue(store.get(id).sending);
            store.finished(id, true);
            assertNull(store.get(id));
        }
    }

    @Test public void editingReplacesTheAlarmIdentityAndPreservesTheDraft() {
        UUID previous = UUID.randomUUID();
        UUID replacement = UUID.randomUUID();
        try (ScheduledMessageStore store = new ScheduledMessageStore(RuntimeEnvironment.getApplication())) {
            store.insert(previous, "7", new Text.Builder().message("Old draft").build(), 100);
            assertFalse(store.reschedule(UUID.randomUUID(), replacement, "Missing", 200));
            assertTrue(store.reschedule(previous, replacement, "New draft", 200));
            assertEquals(1, store.list("7").size());
            assertNull(store.claim(previous, 100));
            assertNull(store.claim(replacement, 199));
            assertEquals("New draft", store.get(replacement).body);
            assertNotNull(store.delete(replacement));
            assertNull(store.claim(replacement, 200));
        }
    }
}
