package gregochr.lights;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Where the sun is on a day: the seam between the daylight gate and the library that calculates it, so the gate's
 * decisions can be tested at exact, fixed times.
 */
public interface SunTimes {

    /**
     * The local time the sun rises.
     *
     * @param latitude  degrees north
     * @param longitude degrees east
     * @param date      the local date
     * @param zone      the zone the result is expressed in
     * @return sunrise as a local date and time in {@code zone}
     */
    LocalDateTime sunrise(double latitude, double longitude, LocalDate date, ZoneId zone);

    /**
     * The local time the sun sets.
     *
     * @param latitude  degrees north
     * @param longitude degrees east
     * @param date      the local date
     * @param zone      the zone the result is expressed in
     * @return sunset as a local date and time in {@code zone}
     */
    LocalDateTime sunset(double latitude, double longitude, LocalDate date, ZoneId zone);
}
