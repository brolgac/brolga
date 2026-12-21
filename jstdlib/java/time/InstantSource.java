package java.time;

import java.util.Objects;

/** A source of instants, which a {@link Clock} extends with a time-zone. */
public interface InstantSource {
    /** The system clock's instants, with no time-zone. */
    static InstantSource system() {
        return Clock.SystemInstantSource.INSTANCE;
    }

    /** A source that always returns {@code fixedInstant}; the same clock as {@code Clock.fixed(fixedInstant, UTC)}. */
    static InstantSource fixed(Instant fixedInstant) {
        Objects.requireNonNull(fixedInstant, "fixedInstant");
        return new Clock.FixedClock(fixedInstant, ZoneOffset.UTC);
    }

    /** The source's instants truncated to a multiple of {@code tickDuration}, through its UTC clock. */
    static InstantSource tick(InstantSource baseSource, Duration tickDuration) {
        Objects.requireNonNull(baseSource, "baseSource");
        return Clock.tick(baseSource.withZone(ZoneOffset.UTC), tickDuration);
    }

    /** The source's instants moved by {@code offsetDuration}, through its UTC clock. */
    static InstantSource offset(InstantSource baseSource, Duration offsetDuration) {
        Objects.requireNonNull(baseSource, "baseSource");
        return Clock.offset(baseSource.withZone(ZoneOffset.UTC), offsetDuration);
    }

    /** The current instant. */
    Instant instant();

    /** The current instant in milliseconds since the epoch. */
    default long millis() {
        return instant().toEpochMilli();
    }

    /** A clock that reads this source and converts its instants in {@code zone}. */
    default Clock withZone(ZoneId zone) {
        return new Clock.SourceClock(this, zone);
    }
}
