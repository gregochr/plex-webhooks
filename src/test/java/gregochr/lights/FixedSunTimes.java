package gregochr.lights;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** A {@link SunTimes} that returns fixed local times (or fails) and remembers what it was asked. */
final class FixedSunTimes implements SunTimes {
    /** One question put to the seam. */
    record Ask(String which, double latitude, double longitude, LocalDate date, ZoneId zone) {
    }

    private final LocalDateTime sunrise;
    private final LocalDateTime sunset;
    private final RuntimeException failure;
    private final List<Ask> asked = new ArrayList<>();

    FixedSunTimes(LocalDateTime sunrise, LocalDateTime sunset) {
        this(sunrise, sunset, null);
    }

    private FixedSunTimes(LocalDateTime sunrise, LocalDateTime sunset, RuntimeException failure) {
        this.sunrise = sunrise;
        this.sunset = sunset;
        this.failure = failure;
    }

    /** Sun times that throw. */
    static FixedSunTimes failing(RuntimeException failure) {
        return new FixedSunTimes(null, null, failure);
    }

    List<Ask> asked() {
        return asked;
    }

    @Override
    public LocalDateTime sunrise(double latitude, double longitude, LocalDate date, ZoneId zone) {
        asked.add(new Ask("sunrise", latitude, longitude, date, zone));
        if (failure != null) {
            throw failure;
        }
        return sunrise;
    }

    @Override
    public LocalDateTime sunset(double latitude, double longitude, LocalDate date, ZoneId zone) {
        asked.add(new Ask("sunset", latitude, longitude, date, zone));
        if (failure != null) {
            throw failure;
        }
        return sunset;
    }
}
