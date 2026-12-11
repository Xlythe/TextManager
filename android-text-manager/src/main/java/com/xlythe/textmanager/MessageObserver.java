package com.xlythe.textmanager;

import android.net.Uri;

/**
 * Will notify you whenever messages are changed.
 */
public interface MessageObserver {
    /**
     * There has been a change, and you need to refresh the ui.
     * */
    void notifyDataChanged();

    /** A tracked send wrote this provider row. Called on the main thread. */
    default void notifyOutgoingMessageStored(String token, Uri row) {}
}
