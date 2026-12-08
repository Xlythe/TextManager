package com.xlythe.sms.drawable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.xlythe.sms.util.FakeThreadsProvider;
import com.xlythe.textmanager.text.ShadowContact;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
public class ProfileDrawableTest {
    // The application the avatars are drawn for.
    private final Context context = RuntimeEnvironment.getApplication();

    // The telephony provider's threads, which must not change.
    private FakeThreadsProvider provider;

    @Before
    public void setUp() {
        provider = FakeThreadsProvider.install(context);
    }

    @Test
    public void drawingAvatarsNeverCreatesAConversation() {
        // A group avatar, as the thread list and notifications draw one: nobody here has a conversation.
        new ProfileDrawable(context, ShadowContact.getInstance("+1 555-010-0171", "Ana"),
                ShadowContact.getInstance("+1 555-010-0172", "Ben"),
                ShadowContact.getInstance("+1 555-010-0173", "Cleo"));

        assertEquals(Collections.emptyList(), provider.created);
        assertTrue(provider.queries.toString(), !provider.queries.contains("/threadID"));
    }

    @Test
    public void drawingTheUsersOwnAvatarNeverCreatesAConversationWithThemself() {
        // The notification's reply history draws the user's own number.
        new ProfileDrawable(context, ShadowContact.getInstance("+1 555-010-0174", "Me"));

        assertEquals(Collections.emptyList(), provider.created);
    }
}
