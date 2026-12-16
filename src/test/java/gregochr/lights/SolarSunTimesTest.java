package gregochr.lights;

import gregochr.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real calculator behind the seam, at a mid-latitude placeholder and with wide margins (no exact minutes). */
@DisplayName("Sun times from solar-utils")
class SolarSunTimesTest {
    private static final ZoneId LONDON = ZoneId.of("Europe/London");
    private final SolarSunTimes sun = new SolarSunTimes();

    private static void assertBetween(LocalTime from, LocalTime to, LocalDateTime actual) {
        LocalTime time = actual.toLocalTime();
        assertTrue(!time.isBefore(from) && !time.isAfter(to), time + " is not between " + from + " and " + to);
    }

    @DisplayName("A June day in a BST zone rises early and sets late, in local time")
    @Test
    void june() {
        LocalDate day = LocalDate.of(2024, 6, 15);

        assertBetween(LocalTime.of(4, 0), LocalTime.of(5, 30), sun.sunrise(51.5, 0.0, day, LONDON));
        assertBetween(LocalTime.of(20, 30), LocalTime.of(22, 0), sun.sunset(51.5, 0.0, day, LONDON));
        assertEquals(day, sun.sunset(51.5, 0.0, day, LONDON).toLocalDate());
    }

    @DisplayName("A December day rises late and sets early")
    @Test
    void december() {
        LocalDate day = LocalDate.of(2024, 12, 15);

        assertBetween(LocalTime.of(7, 0), LocalTime.of(9, 0), sun.sunrise(51.5, 0.0, day, LONDON));
        assertBetween(LocalTime.of(15, 0), LocalTime.of(17, 0), sun.sunset(51.5, 0.0, day, LONDON));
    }

    @DisplayName("In polar midsummer the library gives no sunrise before sunset, which the gate relies on")
    @Test
    void polarDayGivesNoSunriseBeforeSunset() {
        LocalDate day = LocalDate.of(2024, 6, 15);

        LocalDateTime sunrise = sun.sunrise(80.0, 0.0, day, ZoneOffset.UTC);
        LocalDateTime sunset = sun.sunset(80.0, 0.0, day, ZoneOffset.UTC);

        assertFalse(sunrise.isBefore(sunset), sunrise + " " + sunset);
    }

    @DisplayName("Through the gate, with the real calculation: light at midday, dark at night, in June and December")
    @ParameterizedTest(name = "{0} is daylight: {1}")
    @CsvSource({
        "2024-06-15T11:00:00Z, true",
        "2024-06-15T23:30:00Z, false",
        "2024-06-15T02:00:00Z, false",
        "2024-12-15T12:00:00Z, true",
        "2024-12-15T20:00:00Z, false",
        "2024-12-15T04:00:00Z, false"})
    void throughTheGate(String instant, boolean daylight) {
        MutableClock clock = new MutableClock();
        clock.set(Instant.parse(instant));
        DaylightGate gate = new DaylightGate(new DaylightSettings("true", "51.5", "0.0", "", ""), sun, clock);

        assertEquals(daylight, gate.isDaylight());
    }

    @DisplayName("Through the gate in polar midsummer the lights still act (fail open)")
    @Test
    void polarDayFailsOpenThroughTheGate() {
        MutableClock clock = new MutableClock();
        clock.set(Instant.parse("2024-06-15T12:00:00Z"));
        // The gate accepts no latitude beyond 65, so ask the seam at 80 through a gate that is handed it.
        SunTimes polar = new SunTimes() {
            @Override
            public LocalDateTime sunrise(double latitude, double longitude, LocalDate date, ZoneId zone) {
                return sun.sunrise(80.0, 0.0, date, zone);
            }

            @Override
            public LocalDateTime sunset(double latitude, double longitude, LocalDate date, ZoneId zone) {
                return sun.sunset(80.0, 0.0, date, zone);
            }
        };
        DaylightGate gate = new DaylightGate(new DaylightSettings("true", "51.5", "0.0", "", ""), polar, clock);

        assertFalse(gate.isDaylight());
    }
}
