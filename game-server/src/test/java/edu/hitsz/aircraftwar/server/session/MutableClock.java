package edu.hitsz.aircraftwar.server.session;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

final class MutableClock extends Clock {
    static final Instant START = Instant.parse("2026-11-11T08:00:00.123456789Z");
    private final AtomicReference<Instant> now = new AtomicReference<>(START);

    void set(Instant value) {
        now.set(value);
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(instant(), zone);
    }

    @Override
    public Instant instant() {
        return now.get();
    }
}
