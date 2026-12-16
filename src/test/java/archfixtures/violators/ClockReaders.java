package archfixtures.violators;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;

/** Reads the clock behind the injected one, in every way the wall-clock rules ban. */
public class ClockReaders {

    /** @return now from Instant */
    public Instant instantNow() {
        return Instant.now();
    }

    /** @return now from LocalDate */
    public LocalDate localDateNow() {
        return LocalDate.now();
    }

    /** @return the time from a clock that was handed in, which is the permitted way to read it */
    public LocalTime timeFrom(Clock clock) {
        return LocalTime.now(clock);
    }

    /** @return the system time in milliseconds */
    public long currentMillis() {
        return System.currentTimeMillis();
    }

    /** @return the system time in nanoseconds */
    public long nanos() {
        return System.nanoTime();
    }

    /** @return a duration between two instants */
    public Duration durationBetween(Instant from, Instant to) {
        return Duration.between(from, to);
    }

    /** @return the milliseconds between two instants through ChronoUnit */
    public long unitBetween(Instant from, Instant to) {
        return ChronoUnit.MILLIS.between(from, to);
    }

    /** @return the milliseconds until another instant */
    public long until(Instant from, Instant to) {
        return from.until(to, ChronoUnit.MILLIS);
    }
}
