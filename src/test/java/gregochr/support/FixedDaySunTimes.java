package gregochr.support;

import gregochr.lights.SunTimes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** The same sun every day: sunrise 06:30 and sunset 18:10 local; when constructed to fail, sunrise throws. */
public final class FixedDaySunTimes implements SunTimes {
    private final boolean fails;

    /** A sun that works. */
    public FixedDaySunTimes() {
        this(false);
    }

    /**
     * A sun that works, or one whose sunrise fails.
     *
     * @param fails whether {@link #sunrise} throws
     */
    public FixedDaySunTimes(boolean fails) {
        this.fails = fails;
    }

    @Override
    public LocalDateTime sunrise(double latitude, double longitude, LocalDate date, ZoneId zone) {
        if (fails) {
            throw new IllegalStateException("no sun");
        }
        return date.atTime(6, 30);
    }

    @Override
    public LocalDateTime sunset(double latitude, double longitude, LocalDate date, ZoneId zone) {
        return date.atTime(18, 10);
    }
}
