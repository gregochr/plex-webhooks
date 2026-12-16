package gregochr.lights;

import gregochr.services.config.PropertiesUpdatedEvent;
import gregochr.support.LogCapture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Daylight settings")
class DaylightSettingsTest {

    private static void update(DaylightSettings settings, String key, String value) {
        Map<String, String> updates = new HashMap<>();
        updates.put(key, value);
        settings.onPropertiesUpdated(new PropertiesUpdatedEvent(settings, updates));
    }

    @DisplayName("With nothing set the gate is off, and nothing is logged")
    @Test
    void nothingSetIsOff() {
        try (LogCapture log = new LogCapture(DaylightSettings.class)) {
            DaylightSettings settings = new DaylightSettings("", "", "", "", "");

            assertEquals(Optional.empty(), settings.active());
            assertTrue(log.warnings().isEmpty());
        }
    }

    @DisplayName("Absent values (null) read as not set")
    @Test
    void nullsAreNotSet() {
        assertEquals(Optional.empty(), new DaylightSettings(null, null, null, null, null).active());
    }

    @DisplayName("Switched off, the other values are not even read, and nothing is logged")
    @Test
    void offIgnoresTheRest() {
        try (LogCapture log = new LogCapture(DaylightSettings.class)) {
            DaylightSettings settings = new DaylightSettings("false", "nonsense", "", "-4", "Nowhere");

            assertEquals(Optional.empty(), settings.active());
            assertTrue(log.warnings().isEmpty());
        }
    }

    @DisplayName("A complete set of values is read, with its offset as minutes and its zone")
    @Test
    void completeSettings() {
        DaylightSettings settings = new DaylightSettings("true", "12.5", "-34.25", "45", "Asia/Tokyo");

        assertEquals(Optional.of(new DaylightSettings.Active(12.5, -34.25, Duration.ofMinutes(45),
                ZoneId.of("Asia/Tokyo"))), settings.active());
    }

    @DisplayName("The offset defaults to none and the zone to Europe/London")
    @Test
    void defaults() {
        DaylightSettings settings = new DaylightSettings("true", "12.5", "-34.25", "", "");

        assertEquals(Optional.of(new DaylightSettings.Active(12.5, -34.25, Duration.ZERO,
                ZoneId.of("Europe/London"))), settings.active());
    }

    @DisplayName("The switch ignores case and spaces, and so do the numbers")
    @Test
    void caseAndSpaces() {
        DaylightSettings settings = new DaylightSettings(" TRUE ", " 12.5 ", " -34.25 ", " 45 ", " Asia/Tokyo ");

        assertEquals(Optional.of(new DaylightSettings.Active(12.5, -34.25, Duration.ofMinutes(45),
                ZoneId.of("Asia/Tokyo"))), settings.active());
    }

    @DisplayName("The limits themselves are valid")
    @ParameterizedTest(name = "latitude {0}, longitude {1}, offset {2}")
    @CsvSource({"65, 180, 180", "-65, -180, 0", "0, 0, 0"})
    void limitsAreValid(String latitude, String longitude, String offset) {
        DaylightSettings settings = new DaylightSettings("true", latitude, longitude, offset, "");

        assertTrue(settings.active().isPresent());
    }

    @DisplayName("An invalid or missing value turns the gate off with one warning naming the setting, not the value")
    @ParameterizedTest(name = "{4}")
    @CsvSource(value = {
        "yes, 10.5, 20.5, 0, UTC, daylight.enabled",
        "true, , 20.5, 0, UTC, daylight.latitude is required",
        "true, 10.5, , 0, UTC, daylight.longitude is required",
        "true, north, 20.5, 0, UTC, daylight.latitude is not a number",
        "true, 10.5, east, 0, UTC, daylight.longitude is not a number",
        "true, NaN, 20.5, 0, UTC, daylight.latitude must be between",
        "true, Infinity, 20.5, 0, UTC, daylight.latitude must be between",
        "true, 65.5, 20.5, 0, UTC, daylight.latitude must be between",
        "true, -65.5, 20.5, 0, UTC, daylight.latitude must be between",
        "true, 10.5, 180.5, 0, UTC, daylight.longitude must be between",
        "true, 10.5, -180.5, 0, UTC, daylight.longitude must be between",
        "true, 10.5, 20.5, -1, UTC, daylight.offset-minutes must be",
        "true, 10.5, 20.5, 181, UTC, daylight.offset-minutes must be",
        "true, 10.5, 20.5, 1.5, UTC, daylight.offset-minutes must be",
        "true, 10.5, 20.5, soon, UTC, daylight.offset-minutes must be",
        "true, 10.5, 20.5, 0, Nowhere/Land, daylight.zone is not a time zone"})
    void invalidValuesTurnTheGateOff(String enabled, String latitude, String longitude, String offset, String zone,
            String expectedWarning) {
        try (LogCapture log = new LogCapture(DaylightSettings.class)) {
            DaylightSettings settings = new DaylightSettings(enabled, latitude, longitude, offset, zone);

            assertEquals(Optional.empty(), settings.active());
            assertEquals(1, log.warnings().size());
            String warning = log.warnings().get(0);
            assertTrue(warning.contains(expectedWarning), warning);
            assertTrue(warning.contains("lights act at any time"), warning);
            for (String value : new String[] {latitude, longitude, "Nowhere/Land", "north", "east", "soon", "yes"}) {
                if (value != null && value.length() > 2 && !expectedWarning.contains(value)) {
                    assertFalse(warning.contains(value.trim()), warning);
                }
            }
        }
    }

    @DisplayName("When several values are bad the one warning names the first, in the order enabled, latitude, "
            + "longitude, offset, zone")
    @Test
    void firstProblemIsReported() {
        try (LogCapture log = new LogCapture(DaylightSettings.class)) {
            new DaylightSettings("true", "x", "y", "z", "w");
            new DaylightSettings("true", "1", "y", "z", "w");
            new DaylightSettings("true", "1", "2", "z", "w");
            new DaylightSettings("true", "1", "2", "3", "w");

            assertEquals(4, log.warnings().size());
            assertTrue(log.warnings().get(0).contains("daylight.latitude"), log.warnings().get(0));
            assertTrue(log.warnings().get(1).contains("daylight.longitude"), log.warnings().get(1));
            assertTrue(log.warnings().get(2).contains("daylight.offset-minutes"), log.warnings().get(2));
            assertTrue(log.warnings().get(3).contains("daylight.zone"), log.warnings().get(3));
            assertFalse(log.warnings().get(0).contains("daylight.longitude"), log.warnings().get(0));
        }
    }

    @DisplayName("A reload turns the gate on, changes a value, and turns it off, without a restart")
    @Test
    void reloadChangesTheSettings() {
        DaylightSettings settings = new DaylightSettings("", "", "", "", "");

        update(settings, "daylight.latitude", "12.5");
        update(settings, "daylight.longitude", "-34.25");
        assertEquals(Optional.empty(), settings.active());

        update(settings, "daylight.enabled", "true");
        assertEquals(Optional.of(new DaylightSettings.Active(12.5, -34.25, Duration.ZERO, ZoneId.of("Europe/London"))),
                settings.active());

        update(settings, "daylight.offset-minutes", "20");
        update(settings, "daylight.zone", "Asia/Tokyo");
        assertEquals(Optional.of(new DaylightSettings.Active(12.5, -34.25, Duration.ofMinutes(20),
                ZoneId.of("Asia/Tokyo"))), settings.active());

        update(settings, "daylight.enabled", "false");
        assertEquals(Optional.empty(), settings.active());
    }

    @DisplayName("A reload that removes a value (null) reads as not set")
    @Test
    void reloadWithNullValue() {
        DaylightSettings settings = new DaylightSettings("true", "12.5", "-34.25", "45", "Asia/Tokyo");

        update(settings, "daylight.offset-minutes", null);
        update(settings, "daylight.zone", null);

        assertEquals(Optional.of(new DaylightSettings.Active(12.5, -34.25, Duration.ZERO, ZoneId.of("Europe/London"))),
                settings.active());
    }

    @DisplayName("An update of other settings changes nothing and logs nothing")
    @Test
    void otherUpdatesAreIgnored() {
        DaylightSettings settings = new DaylightSettings("true", "12.5", "-34.25", "", "");
        DaylightSettings.Snapshot before = settings.snapshot();
        try (LogCapture log = new LogCapture(DaylightSettings.class)) {
            update(settings, "hue.group", "rooms/lounge");

            assertSame(before, settings.snapshot());
            assertTrue(settings.active().isPresent());
            assertTrue(log.warnings().isEmpty());
        }
    }

    @DisplayName("A reload to a bad value turns the gate off with a warning, and fixing it turns it back on")
    @Test
    void reloadToBadAndBack() {
        DaylightSettings settings = new DaylightSettings("true", "12.5", "-34.25", "", "");
        try (LogCapture log = new LogCapture(DaylightSettings.class)) {
            update(settings, "daylight.latitude", "99");

            assertEquals(Optional.empty(), settings.active());
            assertEquals(1, log.warnings().size());

            update(settings, "daylight.latitude", "12.5");

            assertTrue(settings.active().isPresent());
            assertEquals(1, log.warnings().size());
        }
    }

    @DisplayName("The same bad values are warned about once, and a different bad value warns again")
    @Test
    void warnsOncePerDistinctBadValue() {
        DaylightSettings settings = new DaylightSettings("true", "99", "-34.25", "", "");
        try (LogCapture log = new LogCapture(DaylightSettings.class)) {
            update(settings, "daylight.latitude", "99");
            update(settings, "daylight.zone", "");
            assertEquals(0, log.warnings().size());

            update(settings, "daylight.latitude", "98");
            assertEquals(1, log.warnings().size());

            update(settings, "daylight.latitude", "98");
            assertEquals(1, log.warnings().size());

            update(settings, "daylight.latitude", "99");
            assertEquals(2, log.warnings().size());
        }
    }

    @DisplayName("Fixing the values and breaking them again warns again")
    @Test
    void warnsAgainAfterAFix() {
        DaylightSettings settings = new DaylightSettings("true", "99", "-34.25", "", "");
        try (LogCapture log = new LogCapture(DaylightSettings.class)) {
            update(settings, "daylight.latitude", "12.5");
            update(settings, "daylight.latitude", "99");

            assertEquals(1, log.warnings().size());
        }
    }

    @DisplayName("The snapshot holds the five values trimmed, in order, with a null as empty, and cannot be changed")
    @Test
    void snapshotValues() {
        DaylightSettings.Snapshot snapshot = new DaylightSettings(" true ", " 12.5", "-34.25 ", null, " Asia/Tokyo ")
                .snapshot();

        assertEquals(List.of("daylight.enabled", "daylight.latitude", "daylight.longitude",
                "daylight.offset-minutes", "daylight.zone"), List.copyOf(snapshot.values().keySet()));
        assertEquals(List.of("true", "12.5", "-34.25", "", "Asia/Tokyo"), List.copyOf(snapshot.values().values()));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.values().put("daylight.zone", "UTC"));
    }

    @DisplayName("The snapshot says the gate is on, with no problem, when the settings are good")
    @Test
    void snapshotOn() {
        DaylightSettings.Snapshot snapshot = new DaylightSettings("true", "12.5", "-34.25", "", "").snapshot();

        assertTrue(snapshot.active().isPresent());
        assertEquals(Optional.empty(), snapshot.problem());
    }

    @DisplayName("The snapshot says the gate is simply off, with no problem, when it is switched off")
    @Test
    void snapshotOff() {
        DaylightSettings.Snapshot snapshot = new DaylightSettings("false", "nonsense", "", "", "").snapshot();

        assertEquals(Optional.empty(), snapshot.active());
        assertEquals(Optional.empty(), snapshot.problem());
        assertEquals("nonsense", snapshot.values().get("daylight.latitude"));
    }

    @DisplayName("The snapshot names the problem, never the value, when a setting is wrong")
    @Test
    void snapshotProblem() {
        DaylightSettings.Snapshot snapshot = new DaylightSettings("true", "BAD-CANARY", "20.5", "", "").snapshot();

        assertEquals(Optional.empty(), snapshot.active());
        assertEquals(Optional.of("daylight.latitude is not a number"), snapshot.problem());
    }

    @DisplayName("A reload replaces the whole snapshot at once: values, state and problem together")
    @Test
    void reloadSwapsTheSnapshotWhole() {
        DaylightSettings settings = new DaylightSettings("true", "99", "20.5", "", "");
        DaylightSettings.Snapshot before = settings.snapshot();

        settings.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("daylight.latitude", "12.5",
                "daylight.zone", "UTC")));
        DaylightSettings.Snapshot after = settings.snapshot();

        assertEquals("99", before.values().get("daylight.latitude"));
        assertTrue(before.problem().isPresent());
        assertEquals("12.5", after.values().get("daylight.latitude"));
        assertEquals("UTC", after.values().get("daylight.zone"));
        assertEquals(Optional.empty(), after.problem());
        assertEquals(after.active(), settings.active());
    }
}
