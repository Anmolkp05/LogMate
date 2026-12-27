package com.logmate.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A fake clock, so the test can jump one minute ahead instead of waiting for it. */
class CallCounterTest {

    private final Clock clock = mock(Clock.class);
    private final CallCounter counter = new CallCounter(3, clock);

    @BeforeEach
    void startTheClock() {
        timeIs(1_000_000);
    }

    @Test
    void theCallAfterTheLimitIsRefused() {
        assertThat(IntStream.range(0, 5).mapToObj(i -> counter.allows("riya")))
                .containsExactly(true, true, true, false, false);
    }

    @Test
    void onePersonsCallsDontCountForAnother() {
        IntStream.range(0, 4).forEach(i -> counter.allows("riya"));
        assertThat(counter.allows("arjun")).isTrue();
    }

    @Test
    void everybodyStartsAgainAfterAMinute() {
        IntStream.range(0, 4).forEach(i -> counter.allows("riya"));

        timeIs(1_059_999);
        assertThat(counter.allows("riya")).isFalse();
        timeIs(1_060_000);
        assertThat(counter.allows("riya")).isTrue();
    }

    @Test
    void countsCorrectlyWhenManyCallsArriveTogether() {
        CallCounter big = new CallCounter(500, clock);
        long allowed = IntStream.range(0, 1000).parallel().filter(i -> big.allows("riya")).count();
        assertThat(allowed).isEqualTo(500);
    }

    private void timeIs(long millis) {
        when(clock.millis()).thenReturn(millis);
    }
}
