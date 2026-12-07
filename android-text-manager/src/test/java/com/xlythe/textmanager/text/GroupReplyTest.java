package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;

import android.Manifest;
import android.content.Context;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowSubscriptionManager;
import org.robolectric.shadows.ShadowTelephonyManager;

import java.util.HashSet;
import java.util.Set;

/** Who a reply to a conversation goes to, which must never include the user. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class GroupReplyTest {
    /** The number of the user's first SIM, which sends texts by default. */
    private static final String FIRST_SIM = "+12025550101";

    /** The number of the user's second SIM. */
    private static final String SECOND_SIM = "+12025550102";

    /** Two friends in the group. */
    private static final String ADA = "+12025550147";
    private static final String GRACE = "+12025550148";

    /** The app replying. */
    private final Context context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(RuntimeEnvironment.getApplication());
        app.grantPermissions(Manifest.permission.READ_PHONE_STATE);
        ShadowSubscriptionManager subscriptions = Shadow.extract(context.getSystemService(SubscriptionManager.class));
        subscriptions.setActiveSubscriptionInfos(
                ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder().setId(1).buildSubscriptionInfo(),
                ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder().setId(2).buildSubscriptionInfo());
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(1);
        TelephonyManager phone = context.getSystemService(TelephonyManager.class);
        ShadowTelephonyManager defaultSim = Shadow.extract(phone);
        defaultSim.setLine1Number(FIRST_SIM);
        defaultSim.setSimCountryIso("us");
        defaultSim.setTelephonyManagerForSubscriptionId(1, phone);
        TelephonyManager second = Shadow.newInstanceOf(TelephonyManager.class);
        ShadowTelephonyManager secondSim = Shadow.extract(second);
        secondSim.setLine1Number(SECOND_SIM);
        secondSim.setSimCountryIso("us");
        defaultSim.setTelephonyManagerForSubscriptionId(2, second);
    }

    @Test
    public void aMessageWithoutASimLeavesOutTheUsersOtherSim() {
        Text text = group(-1, SECOND_SIM, ADA, GRACE);
        assertEquals(numbers(ADA, GRACE), replyTo(text));
    }

    @Test
    public void aMessageOnOneSimLeavesOutTheUsersOtherSim() {
        Text text = group(1, SECOND_SIM, ADA, GRACE);
        assertEquals(numbers(ADA, GRACE), replyTo(text));
    }

    @Test
    public void theMessagesOwnSimIsLeftOut() {
        Text text = group(2, SECOND_SIM, ADA, GRACE);
        assertEquals(numbers(ADA, GRACE), replyTo(text));
    }

    @Test
    public void textingYourselfRepliesToYourself() {
        Text text = group(1, FIRST_SIM);
        assertEquals(numbers(FIRST_SIM), replyTo(text));
    }

    @Test
    public void textingBetweenYourSimsRepliesToTheOtherSim() {
        Text text = group(1, FIRST_SIM, SECOND_SIM);
        assertEquals(numbers(SECOND_SIM), replyTo(text));
    }

    private Text group(int subscription, String... members) {
        return new Text.DebugBuilder().addRecipients(context, members).subscriptionId(subscription).message("Hi").build();
    }

    private Set<String> replyTo(Text text) {
        Set<String> numbers = new HashSet<>();
        for (Contact member : TextManager.getInstance(context).getMembersExceptMe(text).get()) {
            numbers.add(member.getNumber());
        }
        return numbers;
    }

    private static Set<String> numbers(String... numbers) {
        Set<String> set = new HashSet<>();
        for (String number : numbers) set.add(number);
        return set;
    }
}
