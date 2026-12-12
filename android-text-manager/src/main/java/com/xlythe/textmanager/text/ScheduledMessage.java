package com.xlythe.textmanager.text;

import java.util.UUID;

/** A conversation draft waiting for its scheduled send. */
public final class ScheduledMessage {
    public final UUID id;
    public final String threadId;
    public final String body;
    public final long sendAt;
    public final int attachmentCount;
    public final boolean sending;
    public final boolean failed;

    ScheduledMessage(UUID id, String threadId, String body, long sendAt, int attachmentCount,
            boolean sending, boolean failed) {
        this.id = id;
        this.threadId = threadId;
        this.body = body;
        this.sendAt = sendAt;
        this.attachmentCount = attachmentCount;
        this.sending = sending;
        this.failed = failed;
    }
}
