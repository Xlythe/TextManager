package com.xlythe.textmanager.text.sms;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Thread-safe, idempotent aggregation of multipart SMS transport callbacks. */
public final class SmsStatusTracker {
    private static final Object LOCK = new Object();

    private final Store store;

    public SmsStatusTracker(Store store) {
        this.store = store;
    }

    public void reset(String messageId, int partCount) {
        validate(messageId, Phase.SENT, 0, partCount);
        synchronized (LOCK) {
            store.write(messageId, new State(partCount));
        }
    }

    public Status record(
            String messageId,
            Phase phase,
            int partIndex,
            int partCount,
            boolean successful) {
        return record(messageId, phase, partIndex, partCount, successful, true);
    }

    public Status record(String messageId, Phase phase, int partIndex, int partCount,
            boolean successful, boolean deliveryReports) {
        return recordUpdate(messageId, phase, partIndex, partCount, successful, deliveryReports).status;
    }

    public Update recordUpdate(String messageId, Phase phase, int partIndex, int partCount,
            boolean successful, boolean deliveryReports) {
        return recordUpdate(messageId, phase, partIndex, partCount, successful, deliveryReports, false);
    }

    public Update recordUpdate(String messageId, Phase phase, int partIndex, int partCount,
            boolean successful, boolean deliveryReports, boolean radioRejectedPart) {
        validate(messageId, phase, partIndex, partCount);
        synchronized (LOCK) {
            State state = store.read(messageId);
            if (state == null || state.partCount != partCount) {
                state = new State(partCount);
            } else {
                state = state.copy();
            }

            boolean newlyFailed = !successful && !state.failed;
            boolean wasRejectedByRadio = state.allPartsRejectedByRadio();
            if (successful) {
                if (phase == Phase.SENT) {
                    state.sentParts.add(partIndex);
                } else {
                    state.deliveredParts.add(partIndex);
                }
            } else {
                state.failed = true;
                if (phase == Phase.SENT && radioRejectedPart) {
                    state.radioRejectedParts.add(partIndex);
                } else {
                    state.hasOtherFailure = true;
                }
            }
            if (state.failed) {
                // Failure stays recorded so a late success for another part cannot revive the message.
                store.write(messageId, state);
                return new Update(Status.FAILED, newlyFailed,
                        !wasRejectedByRadio && state.allPartsRejectedByRadio());
            }
            boolean sent = state.sentParts.size() == partCount;
            if (sent && (!deliveryReports || state.deliveredParts.size() == partCount)) {
                // Nothing further can change a completed message, so its state is not kept.
                store.remove(messageId);
                return new Update(Status.COMPLETE, false, false);
            }
            store.write(messageId, state);
            return new Update(sent ? Status.AWAITING_DELIVERY : Status.PENDING, false, false);
        }
    }

    private static void validate(
            String messageId, Phase phase, int partIndex, int partCount) {
        if (messageId == null || messageId.trim().isEmpty()) {
            throw new IllegalArgumentException("messageId must not be blank");
        }
        if (phase == null) {
            throw new IllegalArgumentException("phase must not be null");
        }
        if (partCount <= 0) {
            throw new IllegalArgumentException("partCount must be positive");
        }
        if (partIndex < 0 || partIndex >= partCount) {
            throw new IllegalArgumentException("partIndex is outside the message");
        }
    }

    public enum Phase {
        SENT,
        DELIVERED
    }

    public enum Status {
        /** Some parts are still waiting for their sent callback. */
        PENDING,
        /** Every part is sent and at least one delivery report is outstanding. */
        AWAITING_DELIVERY,
        COMPLETE,
        FAILED
    }

    /** The current status and whether this callback first marked the message as failed. */
    public static final class Update {
        public final Status status;
        public final boolean newlyFailed;
        public final boolean newlyRejectedByRadio;

        private Update(Status status, boolean newlyFailed, boolean newlyRejectedByRadio) {
            this.status = status;
            this.newlyFailed = newlyFailed;
            this.newlyRejectedByRadio = newlyRejectedByRadio;
        }
    }

    public interface Store {
        State read(String messageId);

        void write(String messageId, State state);

        /** Forgets a message whose outcome is final. A store that keeps every state may ignore it. */
        default void remove(String messageId) {}
    }

    /** Persistable callback state. Collections are defensively copied. */
    public static final class State {
        private final int partCount;
        private boolean failed;
        private final Set<Integer> sentParts;
        private final Set<Integer> deliveredParts;
        private final Set<Integer> radioRejectedParts;
        private boolean hasOtherFailure;

        public State(int partCount) {
            this(partCount, false, Collections.emptySet(), Collections.emptySet());
        }

        public State(
                int partCount,
                boolean failed,
                Set<Integer> sentParts,
                Set<Integer> deliveredParts) {
            this(partCount, failed, sentParts, deliveredParts, Collections.emptySet(), failed);
        }

        public State(int partCount, boolean failed, Set<Integer> sentParts, Set<Integer> deliveredParts,
                Set<Integer> radioRejectedParts, boolean hasOtherFailure) {
            this.partCount = partCount;
            this.failed = failed;
            this.sentParts = new HashSet<>(sentParts);
            this.deliveredParts = new HashSet<>(deliveredParts);
            this.radioRejectedParts = new HashSet<>(radioRejectedParts);
            this.hasOtherFailure = hasOtherFailure;
        }

        public int getPartCount() {
            return partCount;
        }

        public boolean hasFailed() {
            return failed;
        }

        public Set<Integer> getSentParts() {
            return Collections.unmodifiableSet(new HashSet<>(sentParts));
        }

        public Set<Integer> getDeliveredParts() {
            return Collections.unmodifiableSet(new HashSet<>(deliveredParts));
        }

        public Set<Integer> getRadioRejectedParts() {
            return Collections.unmodifiableSet(new HashSet<>(radioRejectedParts));
        }

        public boolean hasOtherFailure() {
            return hasOtherFailure;
        }

        private boolean allPartsRejectedByRadio() {
            return radioRejectedParts.size() == partCount && !hasOtherFailure
                    && sentParts.isEmpty() && deliveredParts.isEmpty();
        }

        private State copy() {
            return new State(partCount, failed, sentParts, deliveredParts, radioRejectedParts, hasOtherFailure);
        }
    }
}
