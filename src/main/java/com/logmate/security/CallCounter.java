package com.logmate.security;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

/**
 * Counts calls per key (a user id or an IP address) and says when someone has made too many.
 *
 * This is a "fixed window": after a minute all counts are thrown away and everybody starts at 0.
 * So the map never holds more than one minute of callers, and needs no cleanup job.
 *
 * The counts live in memory. That is right while LogMate runs as one app. With two copies of the
 * app each would count alone, and the counts would have to move to a shared place such as Redis.
 */
class CallCounter {

    private static final long WINDOW_MILLIS = 60_000;

    private final int maxPerMinute;
    private final Clock clock;
    private final Map<String, Integer> calls = new HashMap<>();
    private long windowStart;

    CallCounter(int maxPerMinute, Clock clock) {
        this.maxPerMinute = maxPerMinute;
        this.clock = clock;
    }

    /** synchronized: requests run at the same time, and two of them must not read the same count. */
    synchronized boolean allows(String key) {
        long now = clock.millis();
        if (now - windowStart >= WINDOW_MILLIS) {
            calls.clear();
            windowStart = now;
        }
        return calls.merge(key, 1, Integer::sum) <= maxPerMinute;
    }
}
