package gregochr.lights;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Whether it is light enough that the lights should not dim. It is light from {@code offset} after sunrise until
 * {@code offset} before sunset, in the configured zone, and dark otherwise.
 *
 * <p>The gate is off by default (see {@link DaylightSettings}), and then it is never "daylight" and never asks
 * {@link SunTimes}. It also <b>fails open</b>: when the sun's times cannot be told (polar day or night, where the
 * calculation gives no sunrise before its sunset, or a failure in the calculation), it says "not daylight", so the
 * lights still act, with one warning a day.
 */
@Component
public class DaylightGate {
    private static final Logger LOGGER = LogManager.getLogger(DaylightGate.class);

    /**
     * Today's sun in the configured zone, and what the gate makes of the moment.
     *
     * @param sunrise     today's sunrise
     * @param sunset      today's sunset
     * @param lightFrom   sunrise plus the offset: the room counts as light from here
     * @param lightUntil  sunset minus the offset: the room counts as dark from here
     * @param daylightNow whether now is from {@code lightFrom} until before {@code lightUntil}
     */
    public record Today(ZonedDateTime sunrise, ZonedDateTime sunset, ZonedDateTime lightFrom,
            ZonedDateTime lightUntil, boolean daylightNow) {
    }

    /**
     * What the dashboard shows of the gate: one consistent read of the settings, and today's sun when the gate is
     * on and the sun's times can be told.
     *
     * @param settings the settings the gate is working from
     * @param today    today's sun; empty when the gate is off or fails open
     */
    public record Report(DaylightSettings.Snapshot settings, Optional<Today> today) {
    }

    private final DaylightSettings settings;
    private final SunTimes sunTimes;
    private final Clock clock;
    private final AtomicReference<LocalDate> warnedOn = new AtomicReference<>();

    /**
     * Creates the gate.
     *
     * @param settings the gate's hot-reloaded settings
     * @param sunTimes the sunrise and sunset source
     * @param clock    the time source
     */
    public DaylightGate(DaylightSettings settings, SunTimes sunTimes, Clock clock) {
        this.settings = settings;
        this.sunTimes = sunTimes;
        this.clock = clock;
    }

    /**
     * Whether the lights should be left alone because it is daylight.
     *
     * @return true only when the gate is on and the sun's times say it is light now
     */
    public boolean isDaylight() {
        return settings.active().flatMap(this::today).map(Today::daylightNow).orElse(false);
    }

    /**
     * The settings and today's sun, for the dashboard. The sun is worked out exactly as {@link #isDaylight} does,
     * including failing open (empty, with the same one warning a day), and only when the gate is on.
     *
     * @return the report
     */
    public Report report() {
        DaylightSettings.Snapshot current = settings.snapshot();
        return new Report(current, current.active().flatMap(this::today));
    }

    private Optional<Today> today(DaylightSettings.Active where) {
        ZonedDateTime now = clock.instant().atZone(where.zone());
        LocalDate today = now.toLocalDate();
        LocalDateTime sunrise;
        LocalDateTime sunset;
        try {
            sunrise = sunTimes.sunrise(where.latitude(), where.longitude(), today, where.zone());
            sunset = sunTimes.sunset(where.latitude(), where.longitude(), today, where.zone());
        } catch (RuntimeException e) {
            warnOncePerDay(today, "the sun times could not be worked out (" + e.getClass().getSimpleName() + ")");
            return Optional.empty();
        }
        if (sunrise == null || sunset == null || !sunrise.isBefore(sunset)) {
            warnOncePerDay(today, "the sun does not rise and set today at this latitude");
            return Optional.empty();
        }
        ZonedDateTime rises = sunrise.atZone(where.zone());
        ZonedDateTime sets = sunset.atZone(where.zone());
        ZonedDateTime lightFrom = rises.plus(where.offset());
        ZonedDateTime lightUntil = sets.minus(where.offset());
        boolean light = !now.isBefore(lightFrom) && now.isBefore(lightUntil);
        return Optional.of(new Today(rises, sets, lightFrom, lightUntil, light));
    }

    private void warnOncePerDay(LocalDate today, String reason) {
        if (!today.equals(warnedOn.getAndSet(today))) {
            LOGGER.warn("[ Daylight gate: {}, so the lights act as if it were dark ]", reason);
        }
    }
}
