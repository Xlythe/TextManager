package com.xlythe.textmanager.text;

/** Builds threads for app tests, which cannot reach the library's package-private constructor. */
public final class TestThreads {
    private TestThreads() {}

    public static Thread of(long id, Text latest) {
        return new Thread(id, 1, 0, latest);
    }
}
