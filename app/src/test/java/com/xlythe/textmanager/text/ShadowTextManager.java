package com.xlythe.textmanager.text;

import static org.robolectric.util.reflector.Reflector.reflector;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@Implements(TextManager.class)
public class ShadowTextManager {
    @RealObject
    private TextManager mRealTextManager;

    private Contact mSelf;

    // Holds getSelf() so a test can observe work that is still in progress; null never holds.
    private CountDownLatch mSelfGate;

    private Map<String, Contact> mContactsByNumber = new HashMap<>();
    private Map<String, Contact> mContactsByName = new HashMap<>();

    @Implementation
    public Contact getSelf() {
        if (mSelfGate != null) {
            try {
                mSelfGate.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException("Interrupted while getSelf() was held", e);
            }
        }
        if (mSelf != null) {
            return mSelf;
        }

        return reflector(TextManagerReflector.class, mRealTextManager).getSelf();
    }

    private String sanitize(String number) {
        return number.replaceAll("[^\\d+]", "");
    }

    @Implementation
    public Contact lookupContact(String arg) {
        if (mContactsByNumber.get(sanitize(arg)) != null) {
            return mContactsByNumber.get(sanitize(arg));
        }
        if (mContactsByName.get(arg) != null) {
            return mContactsByName.get(arg);
        }
        return ShadowContact.getInstance(arg);
    }

    public void addContact(Contact contact) {
        mContactsByNumber.put(sanitize(contact.getNumber()), contact);
        mContactsByName.put(contact.getDisplayName(), contact);
    }

    public void setSelf(Contact self) {
        mSelf = self;
    }

    public void setSelf(String self) {
        mSelf = new Contact(self);
    }

    /** Makes getSelf() wait until the gate opens, for at most ten seconds. */
    public void holdSelfUntil(CountDownLatch gate) {
        mSelfGate = gate;
    }

    /** Calls through to the real TextManager instead of back into this shadow. */
    @ForType(TextManager.class)
    interface TextManagerReflector {
        @Direct
        Contact getSelf();
    }
}
