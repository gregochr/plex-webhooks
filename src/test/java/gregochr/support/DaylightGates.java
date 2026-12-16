package gregochr.support;

import gregochr.lights.DaylightGate;
import gregochr.lights.DaylightSettings;
import gregochr.lights.SunTimes;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** Daylight gates for tests that are not about daylight. */
public final class DaylightGates {
    private DaylightGates() {
    }

    /** A gate that is off, as in a fresh install, and fails the test if it ever asks for the sun's times. */
    public static DaylightGate off() {
        return new DaylightGate(new DaylightSettings("", "", "", "", ""), new ForbiddenSunTimes(),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    }

    private static final class ForbiddenSunTimes implements SunTimes {
        @Override
        public LocalDateTime sunrise(double latitude, double longitude, LocalDate date, ZoneId zone) {
            throw new AssertionError("the gate is off, so it must not ask for the sun's times");
        }

        @Override
        public LocalDateTime sunset(double latitude, double longitude, LocalDate date, ZoneId zone) {
            throw new AssertionError("the gate is off, so it must not ask for the sun's times");
        }
    }
}
