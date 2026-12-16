package gregochr.lights;

import gregochr.services.config.PropertiesUpdatedEvent;
import gregochr.support.LogCapture;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Daylight gate")
class DaylightGateTest {
    private static final ZoneId LONDON = ZoneId.of("Europe/London");

    private final MutableClock clock = new MutableClock();

    private static DaylightSettings on(String offsetMinutes, String zone) {
        return new DaylightSettings("true", "10.5", "20.5", offsetMinutes, zone);
    }

    private DaylightGate gate(DaylightSettings settings, FixedSunTimes sun, String instant) {
        clock.set(Instant.parse(instant));
        return new DaylightGate(settings, sun, clock);
    }

    /** A GMT winter day, 15 January 2024: sunrise 07:00, sunset 17:00 local. */
    private static FixedSunTimes winterDay() {
        return new FixedSunTimes(LocalDateTime.of(2024, 1, 15, 7, 0), LocalDateTime.of(2024, 1, 15, 17, 0));
    }

    @DisplayName("It is daylight from sunrise up to sunset, and dark at sunrise minus a second and at sunset")
    @ParameterizedTest(name = "{0} is daylight: {1}")
    @CsvSource({
        "2024-01-15T06:59:59Z, false",
        "2024-01-15T07:00:00Z, true",
        "2024-01-15T12:00:00Z, true",
        "2024-01-15T16:59:59Z, true",
        "2024-01-15T17:00:00Z, false",
        "2024-01-15T23:00:00Z, false",
        "2024-01-15T00:00:00Z, false"})
    void sunriseAndSunsetBoundaries(String instant, boolean daylight) {
        DaylightGate gate = gate(on("0", "Europe/London"), winterDay(), instant);

        assertEquals(daylight, gate.isDaylight());
    }

    @DisplayName("An offset counts the room as dark that long before sunset and after sunrise")
    @ParameterizedTest(name = "{0} is daylight: {1}")
    @CsvSource({
        "2024-01-15T07:29:59Z, false",
        "2024-01-15T07:30:00Z, true",
        "2024-01-15T16:29:59Z, true",
        "2024-01-15T16:30:00Z, false"})
    void offsetNarrowsTheDay(String instant, boolean daylight) {
        DaylightGate gate = gate(on("30", "Europe/London"), winterDay(), instant);

        assertEquals(daylight, gate.isDaylight());
    }

    @DisplayName("An offset longer than the day leaves no daylight at all")
    @Test
    void offsetLongerThanTheDay() {
        DaylightGate gate = gate(on("180", "Europe/London"),
                new FixedSunTimes(LocalDateTime.of(2024, 1, 15, 10, 0), LocalDateTime.of(2024, 1, 15, 12, 0)),
                "2024-01-15T11:00:00Z");

        assertFalse(gate.isDaylight());
    }

    @DisplayName("On a BST date the sun times are local, so a UTC clock reads them an hour out")
    @ParameterizedTest(name = "{0} is daylight: {1}")
    @CsvSource({
        "2024-06-15T03:59:59Z, false",
        "2024-06-15T04:00:00Z, true",
        "2024-06-15T19:59:59Z, true",
        "2024-06-15T20:00:00Z, false"})
    void bstDate(String instant, boolean daylight) {
        FixedSunTimes sun = new FixedSunTimes(LocalDateTime.of(2024, 6, 15, 5, 0),
                LocalDateTime.of(2024, 6, 15, 21, 0));
        DaylightGate gate = gate(on("0", "Europe/London"), sun, instant);

        assertEquals(daylight, gate.isDaylight());
    }

    @DisplayName("It asks for the date in the configured zone, with the configured place and zone")
    @Test
    void asksForTheLocalDate() {
        FixedSunTimes sun = winterDay();
        // 23:30 UTC on 14 January is already 15 January 08:30 in Tokyo.
        DaylightGate gate = gate(on("0", "Asia/Tokyo"), sun, "2024-01-14T23:30:00Z");

        gate.isDaylight();

        LocalDate tokyoDate = LocalDate.of(2024, 1, 15);
        ZoneId tokyo = ZoneId.of("Asia/Tokyo");
        assertEquals(List.of(new FixedSunTimes.Ask("sunrise", 10.5, 20.5, tokyoDate, tokyo),
                new FixedSunTimes.Ask("sunset", 10.5, 20.5, tokyoDate, tokyo)), sun.asked());
    }

    @DisplayName("The configured zone, not UTC, decides which side of the sun times now falls")
    @Test
    void zoneDecidesTheLocalTime() {
        FixedSunTimes sun = new FixedSunTimes(LocalDateTime.of(2024, 1, 15, 7, 0),
                LocalDateTime.of(2024, 1, 15, 17, 0));
        // 12:00 UTC is 21:00 in Tokyo: after the 17:00 local sunset.
        DaylightGate tokyo = gate(on("0", "Asia/Tokyo"), sun, "2024-01-15T12:00:00Z");
        DaylightGate london = gate(on("0", "Europe/London"), sun, "2024-01-15T12:00:00Z");

        assertFalse(tokyo.isDaylight());
        assertTrue(london.isDaylight());
    }

    @DisplayName("The zone defaults to Europe/London")
    @Test
    void defaultZone() {
        FixedSunTimes sun = winterDay();
        DaylightGate gate = gate(new DaylightSettings("true", "10.5", "20.5", "", ""), sun, "2024-01-15T12:00:00Z");

        assertTrue(gate.isDaylight());
        assertEquals(LONDON, sun.asked().get(0).zone());
    }

    @DisplayName("On the day the clocks go forward an offset is elapsed time, so the window is not a local-clock sum")
    @ParameterizedTest(name = "{0} is daylight: {1}")
    @CsvSource({
        // Sunrise 00:30 GMT, clocks jump 01:00 to 02:00 at 01:00Z: 180 minutes later is 03:30Z (04:30 BST).
        "2024-03-31T03:29:59Z, false",
        "2024-03-31T03:30:00Z, true"})
    void clocksGoForward(String instant, boolean daylight) {
        FixedSunTimes sun = new FixedSunTimes(LocalDateTime.of(2024, 3, 31, 0, 30),
                LocalDateTime.of(2024, 3, 31, 20, 0));
        DaylightGate gate = gate(on("180", "Europe/London"), sun, instant);

        assertEquals(daylight, gate.isDaylight());
    }

    @DisplayName("On the day the clocks go back an offset is elapsed time too")
    @ParameterizedTest(name = "{0} is daylight: {1}")
    @CsvSource({
        // Sunrise 00:30 BST is 23:30Z the day before; 180 minutes later is 02:30Z (02:30 GMT).
        "2024-10-27T02:29:59Z, false",
        "2024-10-27T02:30:00Z, true"})
    void clocksGoBack(String instant, boolean daylight) {
        FixedSunTimes sun = new FixedSunTimes(LocalDateTime.of(2024, 10, 27, 0, 30),
                LocalDateTime.of(2024, 10, 27, 20, 0));
        DaylightGate gate = gate(on("180", "Europe/London"), sun, instant);

        assertEquals(daylight, gate.isDaylight());
    }

    @DisplayName("A sunset offset is elapsed time on the day the clocks go back")
    @ParameterizedTest(name = "{0} is daylight: {1}")
    @CsvSource({
        // Sunset 03:30 local is 03:30Z (after the change); 180 minutes earlier is 00:30Z, not the 23:30Z that
        // subtracting from the local clock would give. The early sunrise only keeps the window open.
        "2024-10-27T00:29:59Z, true",
        "2024-10-27T00:30:00Z, false"})
    void sunsetOffsetOnTheDayTheClocksGoBack(String instant, boolean daylight) {
        FixedSunTimes sun = new FixedSunTimes(LocalDateTime.of(2024, 10, 26, 20, 0),
                LocalDateTime.of(2024, 10, 27, 3, 30));
        DaylightGate gate = gate(on("180", "Europe/London"), sun, instant);

        assertEquals(daylight, gate.isDaylight());
    }

    @DisplayName("A gate that is off never asks for the sun's times")
    @Test
    void offNeverAsks() {
        FixedSunTimes sun = winterDay();
        DaylightGate gate = gate(new DaylightSettings("false", "10.5", "20.5", "0", ""), sun, "2024-01-15T12:00:00Z");

        assertFalse(gate.isDaylight());
        assertTrue(sun.asked().isEmpty());
    }

    @DisplayName("A gate with invalid settings is off and never asks for the sun's times")
    @Test
    void invalidNeverAsks() {
        FixedSunTimes sun = winterDay();
        DaylightGate gate = gate(new DaylightSettings("true", "99", "20.5", "0", ""), sun, "2024-01-15T12:00:00Z");

        assertFalse(gate.isDaylight());
        assertTrue(sun.asked().isEmpty());
    }

    @DisplayName("A reload of the settings changes the next decision, with no restart")
    @Test
    void reloadChangesTheDecision() {
        DaylightSettings settings = new DaylightSettings("", "", "", "", "");
        DaylightGate gate = gate(settings, winterDay(), "2024-01-15T15:00:00Z");
        assertFalse(gate.isDaylight());

        settings.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("daylight.enabled", "true",
                "daylight.latitude", "10.5", "daylight.longitude", "20.5")));
        assertTrue(gate.isDaylight());

        settings.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("daylight.offset-minutes", "180")));
        assertFalse(gate.isDaylight());

        settings.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("daylight.enabled", "false")));
        assertFalse(gate.isDaylight());
    }

    @DisplayName("When the sun does not rise before it sets the gate fails open, with one warning a day")
    @ParameterizedTest(name = "sunrise {0}, sunset {1}")
    @CsvSource({"2024-06-15T00:00:00, 2024-06-15T00:00:00", "2024-06-15T22:00:00, 2024-06-15T04:00:00"})
    void cannotTellFailsOpen(LocalDateTime sunrise, LocalDateTime sunset) {
        DaylightGate gate = gate(on("0", "Europe/London"), new FixedSunTimes(sunrise, sunset),
                "2024-06-15T11:00:00Z");

        try (LogCapture log = new LogCapture(DaylightGate.class)) {
            assertFalse(gate.isDaylight());
            assertFalse(gate.isDaylight());

            assertEquals(1, log.warnings().size());
            assertTrue(log.warnings().get(0).contains("does not rise and set"), log.warnings().get(0));

            clock.set(Instant.parse("2024-06-16T11:00:00Z"));
            assertFalse(gate.isDaylight());

            assertEquals(2, log.warnings().size());
        }
    }

    @DisplayName("Missing sun times fail open, with a warning")
    @Test
    void nullTimesFailOpen() {
        DaylightGate gate = gate(on("0", "Europe/London"), new FixedSunTimes(null, null), "2024-06-15T11:00:00Z");

        try (LogCapture log = new LogCapture(DaylightGate.class)) {
            assertFalse(gate.isDaylight());

            assertEquals(1, log.warnings().size());
        }
    }

    @DisplayName("A missing sunrise alone fails open")
    @Test
    void nullSunriseFailsOpen() {
        DaylightGate gate = gate(on("0", "Europe/London"),
                new FixedSunTimes(null, LocalDateTime.of(2024, 6, 15, 21, 0)), "2024-06-15T11:00:00Z");

        assertFalse(gate.isDaylight());
    }

    @DisplayName("A missing sunset alone fails open")
    @Test
    void nullSunsetFailsOpen() {
        DaylightGate gate = gate(on("0", "Europe/London"),
                new FixedSunTimes(LocalDateTime.of(2024, 6, 15, 5, 0), null), "2024-06-15T11:00:00Z");

        assertFalse(gate.isDaylight());
    }

    @DisplayName("A failure in the calculation fails open, with a warning that names the failure and no coordinates")
    @Test
    void failureFailsOpen() {
        DaylightGate gate = gate(on("0", "Europe/London"),
                FixedSunTimes.failing(new IllegalStateException("10.5 20.5")), "2024-06-15T11:00:00Z");

        try (LogCapture log = new LogCapture(DaylightGate.class)) {
            assertFalse(gate.isDaylight());

            assertEquals(1, log.warnings().size());
            assertTrue(log.warnings().get(0).contains("IllegalStateException"), log.warnings().get(0));
            assertFalse(log.warnings().get(0).contains("10.5"), log.warnings().get(0));
        }
    }

    @DisplayName("A warning is not repeated for the same day, and comes again on the next")
    @Test
    void warnsOncePerDay() {
        DaylightGate gate = gate(on("0", "Europe/London"), FixedSunTimes.failing(new IllegalStateException("x")),
                "2024-06-15T11:00:00Z");

        try (LogCapture log = new LogCapture(DaylightGate.class)) {
            gate.isDaylight();
            clock.set(Instant.parse("2024-06-15T12:00:00Z"));
            gate.isDaylight();
            assertEquals(1, log.warnings().size());

            clock.set(Instant.parse("2024-06-16T12:00:00Z"));
            gate.isDaylight();
            assertEquals(2, log.warnings().size());
        }
    }

    @DisplayName("A good reading logs no warning")
    @Test
    void goodReadingIsQuiet() {
        DaylightGate gate = gate(on("0", "Europe/London"), winterDay(), "2024-01-15T12:00:00Z");

        try (LogCapture log = new LogCapture(DaylightGate.class)) {
            assertTrue(gate.isDaylight());

            assertTrue(log.warnings().isEmpty());
        }
    }

    @DisplayName("The report gives today's sunrise and sunset, with the offset applied as elapsed time, in the zone")
    @Test
    void reportShowsTheSun() {
        DaylightGate gate = gate(on("30", "Europe/London"), winterDay(), "2024-01-15T12:00:00Z");

        DaylightGate.Today today = gate.report().today().orElseThrow();

        assertEquals(ZonedDateTime.of(2024, 1, 15, 7, 0, 0, 0, LONDON), today.sunrise());
        assertEquals(ZonedDateTime.of(2024, 1, 15, 17, 0, 0, 0, LONDON), today.sunset());
        assertEquals(ZonedDateTime.of(2024, 1, 15, 7, 30, 0, 0, LONDON), today.lightFrom());
        assertEquals(ZonedDateTime.of(2024, 1, 15, 16, 30, 0, 0, LONDON), today.lightUntil());
        assertTrue(today.daylightNow());
    }

    @DisplayName("The report says daylight now exactly as isDaylight does, at and around the offset edges")
    @ParameterizedTest(name = "{0} is daylight: {1}")
    @CsvSource({
        "2024-01-15T07:29:59Z, false",
        "2024-01-15T07:30:00Z, true",
        "2024-01-15T16:29:59Z, true",
        "2024-01-15T16:30:00Z, false"})
    void reportAgreesWithTheGate(String instant, boolean daylight) {
        DaylightGate gate = gate(on("30", "Europe/London"), winterDay(), instant);

        assertEquals(daylight, gate.report().today().orElseThrow().daylightNow());
        assertEquals(daylight, gate.isDaylight());
    }

    @DisplayName("The report carries the settings it worked from, and no sun when the gate is off, without asking")
    @Test
    void reportOffHasNoSun() {
        FixedSunTimes sun = winterDay();
        DaylightGate gate = gate(new DaylightSettings("false", "10.5", "20.5", "", ""), sun,
                "2024-01-15T12:00:00Z");

        DaylightGate.Report report = gate.report();

        assertEquals(Optional.empty(), report.today());
        assertEquals("10.5", report.settings().values().get("daylight.latitude"));
        assertTrue(sun.asked().isEmpty());
    }

    @DisplayName("The report has no sun for an invalid gate, and carries the problem, without asking")
    @Test
    void reportInvalidHasNoSun() {
        FixedSunTimes sun = winterDay();
        DaylightGate gate = gate(new DaylightSettings("true", "99", "20.5", "", ""), sun, "2024-01-15T12:00:00Z");

        DaylightGate.Report report = gate.report();

        assertEquals(Optional.empty(), report.today());
        assertEquals(Optional.of("daylight.latitude must be between -65.0 and 65.0"), report.settings().problem());
        assertTrue(sun.asked().isEmpty());
    }

    @DisplayName("The report fails open like the gate: no sun, one warning a day shared with isDaylight")
    @Test
    void reportFailsOpen() {
        DaylightGate gate = gate(on("0", "Europe/London"), FixedSunTimes.failing(new IllegalStateException("x")),
                "2024-06-15T11:00:00Z");

        try (LogCapture log = new LogCapture(DaylightGate.class)) {
            assertEquals(Optional.empty(), gate.report().today());
            assertFalse(gate.isDaylight());
            assertEquals(Optional.empty(), gate.report().today());

            assertEquals(1, log.warnings().size());
            assertTrue(log.warnings().get(0).contains("IllegalStateException"), log.warnings().get(0));
        }
    }

    @DisplayName("The report has no sun when the sun does not rise before it sets, and it asks the configured place")
    @Test
    void reportPolarHasNoSun() {
        FixedSunTimes sun = new FixedSunTimes(LocalDateTime.of(2024, 6, 15, 0, 0), LocalDateTime.of(2024, 6, 15, 0, 0));
        DaylightGate gate = gate(on("0", "Europe/London"), sun, "2024-06-15T11:00:00Z");

        assertEquals(Optional.empty(), gate.report().today());
        assertEquals(2, sun.asked().size());
    }

    @DisplayName("The report follows a reload of the settings")
    @Test
    void reportFollowsReload() {
        DaylightSettings settings = new DaylightSettings("", "", "", "", "");
        DaylightGate gate = gate(settings, winterDay(), "2024-01-15T12:00:00Z");
        assertEquals(Optional.empty(), gate.report().today());

        settings.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("daylight.enabled", "true",
                "daylight.latitude", "10.5", "daylight.longitude", "20.5")));

        assertTrue(gate.report().today().orElseThrow().daylightNow());
    }
}
