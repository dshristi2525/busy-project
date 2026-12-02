package com.ticketing.common;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.stereotype.Component;

/**
 * The single source of "now" for domain logic.
 *
 * <p>Everything time-dependent (SLA clocks, the reopen window, timeline timestamps) reads the time
 * from here instead of calling {@code Instant.now()} directly. That lets tests move time forward to
 * check breaches, and lets the demo seeder replay eight weeks of history through the real service
 * code so the seeded data obeys the same rules as live data.
 */
@Component
public class AppClock {

    private volatile Clock clock = Clock.systemUTC();

    public Instant now() {
        return clock.instant();
    }

    /** Freeze time at the given instant. For tests and the demo seeder only. */
    public void pinTo(Instant instant) {
        this.clock = Clock.fixed(instant, ZoneOffset.UTC);
    }

    /** Return to the real system clock. */
    public void reset() {
        this.clock = Clock.systemUTC();
    }
}
