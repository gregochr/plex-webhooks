package gregochr.lights;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Daylight rules")
class DaylightRulesTest {

    @DisplayName("The five keys, in the order they are saved")
    @Test
    void keys() {
        assertEquals(List.of("daylight.enabled", "daylight.latitude", "daylight.longitude",
                "daylight.offset-minutes", "daylight.zone"), DaylightRules.KEYS);
    }

    @DisplayName("Switched off, or not set, is valid whatever else is set")
    @ParameterizedTest(name = "enabled=''{0}''")
    @CsvSource(value = {"false", "FALSE", "' '"})
    void offIsAlwaysValid(String enabled) {
        assertEquals(Optional.empty(), DaylightRules.parse(Map.of("daylight.enabled", enabled,
                "daylight.latitude", "north", "daylight.offset-minutes", "-4", "daylight.zone", "Nowhere")));
    }

    @DisplayName("A missing or null map entry reads as not set")
    @Test
    void missingIsNotSet() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("daylight.enabled", null);

        assertEquals(Optional.empty(), DaylightRules.parse(values));
        assertEquals(Optional.empty(), DaylightRules.parse(Map.of()));
    }

    @DisplayName("Switched on with good values gives the active settings")
    @Test
    void onIsParsed() {
        Optional<DaylightSettings.Active> active = DaylightRules.parse(Map.of("daylight.enabled", "true",
                "daylight.latitude", " 10.5 ", "daylight.longitude", "-20.5", "daylight.offset-minutes", "45",
                "daylight.zone", "Asia/Tokyo"));

        assertEquals(10.5, active.orElseThrow().latitude());
        assertEquals(-20.5, active.orElseThrow().longitude());
        assertEquals(45, active.orElseThrow().offset().toMinutes());
        assertEquals("Asia/Tokyo", active.orElseThrow().zone().getId());
    }

    @DisplayName("Each problem names its setting, and Invalid carries that key")
    @ParameterizedTest(name = "{5}")
    @CsvSource(value = {
        "yes, 10.5, 20.5, 0, UTC, daylight.enabled, daylight.enabled must be true or false",
        "true, , 20.5, 0, UTC, daylight.latitude, daylight.latitude is required",
        "true, 10.5, , 0, UTC, daylight.longitude, daylight.longitude is required",
        "true, north, 20.5, 0, UTC, daylight.latitude, daylight.latitude is not a number",
        "true, 10.5, east, 0, UTC, daylight.longitude, daylight.longitude is not a number",
        "true, NaN, 20.5, 0, UTC, daylight.latitude, daylight.latitude must be between -65.0 and 65.0",
        "true, 65.5, 20.5, 0, UTC, daylight.latitude, daylight.latitude must be between -65.0 and 65.0",
        "true, -65.5, 20.5, 0, UTC, daylight.latitude, daylight.latitude must be between -65.0 and 65.0",
        "true, 10.5, 180.5, 0, UTC, daylight.longitude, daylight.longitude must be between -180.0 and 180.0",
        "true, 10.5, -180.5, 0, UTC, daylight.longitude, daylight.longitude must be between -180.0 and 180.0",
        "true, 10.5, 20.5, -1, UTC, daylight.offset-minutes, "
                + "daylight.offset-minutes must be a whole number from 0 to 180",
        "true, 10.5, 20.5, 181, UTC, daylight.offset-minutes, "
                + "daylight.offset-minutes must be a whole number from 0 to 180",
        "true, 10.5, 20.5, 1.5, UTC, daylight.offset-minutes, "
                + "daylight.offset-minutes must be a whole number from 0 to 180",
        "true, 10.5, 20.5, 0, Nowhere/Land, daylight.zone, daylight.zone is not a time zone"})
    void problemsNameTheSetting(String enabled, String latitude, String longitude, String offset, String zone,
            String key, String message) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("daylight.enabled", enabled);
        values.put("daylight.latitude", latitude);
        values.put("daylight.longitude", longitude);
        values.put("daylight.offset-minutes", offset);
        values.put("daylight.zone", zone);

        DaylightRules.Invalid invalid = assertThrows(DaylightRules.Invalid.class, () -> DaylightRules.parse(values));

        assertEquals(key, invalid.key());
        assertEquals(message, invalid.getMessage());
    }

    @DisplayName("The limits themselves are valid")
    @ParameterizedTest(name = "latitude {0}, longitude {1}, offset {2}")
    @CsvSource({"65, 180, 180", "-65, -180, 0", "0, 0, 0"})
    void limitsAreValid(String latitude, String longitude, String offset) {
        assertTrue(DaylightRules.parse(Map.of("daylight.enabled", "true", "daylight.latitude", latitude,
                "daylight.longitude", longitude, "daylight.offset-minutes", offset)).isPresent());
    }

    @DisplayName("checkedUpdates returns the five keys, trimmed, with a missing value as empty")
    @Test
    void checkedUpdatesTrims() {
        Map<String, String> updates = DaylightRules.checkedUpdates(true, " 10.5 ", " -20.5", null, " UTC ");

        assertEquals(List.of("daylight.enabled", "daylight.latitude", "daylight.longitude",
                "daylight.offset-minutes", "daylight.zone"), List.copyOf(updates.keySet()));
        assertEquals(List.of("true", "10.5", "-20.5", "", "UTC"), List.copyOf(updates.values()));
    }

    @DisplayName("checkedUpdates accepts off with nothing else, writing false")
    @Test
    void checkedUpdatesOff() {
        assertEquals(List.of("false", "", "", "", ""),
                List.copyOf(DaylightRules.checkedUpdates(false, null, null, null, null).values()));
    }

    @DisplayName("checkedUpdates refuses a missing switch, naming it")
    @Test
    void checkedUpdatesMissingSwitch() {
        DaylightRules.Invalid invalid = assertThrows(DaylightRules.Invalid.class,
                () -> DaylightRules.checkedUpdates(null, "10.5", "20.5", "0", "UTC"));

        assertEquals("daylight.enabled", invalid.key());
    }

    @DisplayName("checkedUpdates refuses a value that is not a single line, in any field, even while off")
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"1\n2", "1\r2", "1\r\n2", "1\u00002", "1\t2"})
    void checkedUpdatesRefusesMultiLine(String value) {
        List<Runnable> attempts = List.of(
                () -> DaylightRules.checkedUpdates(false, value, "", "", ""),
                () -> DaylightRules.checkedUpdates(false, "", value, "", ""),
                () -> DaylightRules.checkedUpdates(false, "", "", value, ""),
                () -> DaylightRules.checkedUpdates(false, "", "", "", value));
        String[] keys = {"daylight.latitude", "daylight.longitude", "daylight.offset-minutes", "daylight.zone"};
        for (int i = 0; i < attempts.size(); i++) {
            DaylightRules.Invalid invalid = assertThrows(DaylightRules.Invalid.class, attempts.get(i)::run);
            assertEquals(keys[i] + " must be a single line", invalid.getMessage());
        }
    }

    private static final String[] TEXT_KEYS = {"daylight.latitude", "daylight.longitude", "daylight.offset-minutes",
        "daylight.zone"};

    private static Map<String, String> good(Boolean enabled, int field, String value) {
        String[] fields = {"10.5", "20.5", "30", "UTC"};
        fields[field] = value;
        return DaylightRules.checkedUpdates(enabled, fields[0], fields[1], fields[2], fields[3]);
    }

    @DisplayName("Characters the properties syntax reads as more than a value are refused in every field, on or off: "
            + "a trailing or embedded backslash, = : # ! and a space inside")
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"4\\", "\\", "4\\5", "4=5", "4:5", "4#5", "4!5", "4 5", "4é5", "4;5", "4,5"})
    void formatIsStrictOnAndOff(String value) {
        for (Boolean enabled : new Boolean[] {true, false}) {
            for (int field = 0; field < TEXT_KEYS.length; field++) {
                int index = field;
                DaylightRules.Invalid invalid = assertThrows(DaylightRules.Invalid.class,
                        () -> good(enabled, index, value), TEXT_KEYS[field] + " " + enabled);
                assertEquals(TEXT_KEYS[field], invalid.key());
            }
        }
    }

    @DisplayName("Format problems read as the existing ones: a number, whole minutes, a time zone")
    @Test
    void formatMessages() {
        assertEquals("daylight.latitude is not a number",
                assertThrows(DaylightRules.Invalid.class, () -> good(false, 0, "1e1")).getMessage());
        assertEquals("daylight.longitude is not a number",
                assertThrows(DaylightRules.Invalid.class, () -> good(false, 1, "NaN")).getMessage());
        assertEquals("daylight.offset-minutes must be a whole number from 0 to 180",
                assertThrows(DaylightRules.Invalid.class, () -> good(false, 2, "-1")).getMessage());
        assertEquals("daylight.zone is not a time zone",
                assertThrows(DaylightRules.Invalid.class, () -> good(false, 3, "UTC+01:00")).getMessage());
    }

    @DisplayName("The zone is capped in length, on or off")
    @Test
    void zoneLengthIsCapped() {
        String longest = "A".repeat(DaylightRules.MAX_ZONE_LENGTH);
        String tooLong = longest + "A";

        assertEquals(longest, good(false, 3, longest).get("daylight.zone"));
        assertThrows(DaylightRules.Invalid.class, () -> good(false, 3, tooLong));
        assertThrows(DaylightRules.Invalid.class, () -> good(true, 3, tooLong));
    }

    @DisplayName("Off checks only the format: an out-of-range value, or a zone that does not exist, is saved")
    @Test
    void offChecksFormatOnly() {
        Map<String, String> saved = DaylightRules.checkedUpdates(false, "99", "-999.5", "999", "Mars/Olympus");

        assertEquals(List.of("false", "99", "-999.5", "999", "Mars/Olympus"), List.copyOf(saved.values()));
    }

    @DisplayName("Well-formed numbers and zones are accepted: signs, a leading or trailing point, and + - _ /")
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"+1", "-1.5", ".5", "5.", "0", "Etc/GMT+1", "America/Port-au-Prince", "a_b"})
    void wellFormedIsAccepted(String value) {
        boolean zone = !value.matches("[+-]?[\\d.]+");
        DaylightRules.checkedUpdates(false, zone ? "" : value, zone ? "" : value, "", zone ? value : "");
    }

    @DisplayName("A line break at the very end is only whitespace and is trimmed away, never written")
    @Test
    void trailingBreakIsTrimmed() {
        Map<String, String> updates = DaylightRules.checkedUpdates(true, "10.5\n", "20.5\r\n", "0", "UTC");

        assertEquals("10.5", updates.get("daylight.latitude"));
        assertEquals("20.5", updates.get("daylight.longitude"));
        assertFalse(updates.values().stream().anyMatch(value -> value.contains("\n") || value.contains("\r")));
    }

    @DisplayName("Whatever checkedUpdates accepts, DaylightSettings reads back with no problem, and the reverse")
    @ParameterizedTest(name = "{0}, {1}, {2}, {3}, {4}")
    @CsvSource(value = {
        "true, 10.5, 20.5, 0, UTC",
        "true, 65, 180, 180, Asia/Tokyo",
        "true, 65.1, 20.5, 0, UTC",
        "true, 10.5, 20.5, 181, UTC",
        "true, 10.5, 20.5, 0, Nowhere/Land",
        "true, , 20.5, 0, UTC",
        "false, 99, , 999, Nowhere",
        "false, , , , "})
    void saveAndReadAgree(Boolean enabled, String latitude, String longitude, String offset, String zone) {
        String problem = null;
        Map<String, String> updates = null;
        try {
            updates = DaylightRules.checkedUpdates(enabled, latitude, longitude, offset, zone);
        } catch (DaylightRules.Invalid invalid) {
            problem = invalid.getMessage();
        }
        DaylightSettings read = new DaylightSettings(String.valueOf(enabled), latitude, longitude, offset, zone);

        assertEquals(Optional.ofNullable(problem), read.snapshot().problem());
        if (updates != null) {
            DaylightSettings reloaded = new DaylightSettings(updates.get("daylight.enabled"),
                    updates.get("daylight.latitude"), updates.get("daylight.longitude"),
                    updates.get("daylight.offset-minutes"), updates.get("daylight.zone"));
            assertEquals(read.snapshot().active(), reloaded.snapshot().active());
            assertEquals(Optional.empty(), reloaded.snapshot().problem());
        }
    }
}
