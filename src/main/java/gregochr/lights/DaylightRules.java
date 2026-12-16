package gregochr.lights;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The one definition of what a valid set of {@code daylight.*} settings is, used both when the settings are read
 * ({@link DaylightSettings}) and when the dashboard saves them, so the two can never disagree.
 *
 * <p>Off (blank or {@code false}) is always valid, whatever else is set. On needs a latitude within
 * &plusmn;{@value #MAX_LATITUDE} and a longitude within &plusmn;{@value #MAX_LONGITUDE}; the offset is optional
 * (0 to {@value #MAX_OFFSET_MINUTES} whole minutes) and so is the zone (default {@value #DEFAULT_ZONE}). A problem
 * names the setting and what is wrong, and never repeats the value.
 */
public final class DaylightRules {
    /** {@code daylight.enabled}. */
    public static final String ENABLED = "daylight.enabled";
    /** {@code daylight.latitude}. */
    public static final String LATITUDE = "daylight.latitude";
    /** {@code daylight.longitude}. */
    public static final String LONGITUDE = "daylight.longitude";
    /** {@code daylight.offset-minutes}. */
    public static final String OFFSET = "daylight.offset-minutes";
    /** {@code daylight.zone}. */
    public static final String ZONE = "daylight.zone";
    /** All five keys, in the order they are read and saved. */
    public static final List<String> KEYS = List.of(ENABLED, LATITUDE, LONGITUDE, OFFSET, ZONE);

    /** The zone used when {@code daylight.zone} is not set. */
    public static final String DEFAULT_ZONE = "Europe/London";
    /** The furthest latitude, north or south, where the calculation is reliable: beyond it the gate is off. */
    public static final double MAX_LATITUDE = 65;
    /** The furthest longitude, east or west. */
    public static final double MAX_LONGITUDE = 180;
    /** The longest offset, in minutes. */
    public static final int MAX_OFFSET_MINUTES = 180;

    /** The longest zone id a save accepts (the longest real one is 32 characters). */
    static final int MAX_ZONE_LENGTH = 64;

    private static final Pattern DECIMAL = Pattern.compile("[+-]?(\\d+\\.?\\d*|\\.\\d+)");
    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern ZONE_CHARS = Pattern.compile("[A-Za-z0-9/_+-]+");

    private DaylightRules() {
    }

    /** A setting that is not valid; the message names it and the problem, never the value. */
    public static final class Invalid extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        private final String key;

        Invalid(String key, String problem, Throwable cause) {
            super(key + " " + problem, cause);
            this.key = key;
        }

        /**
         * The setting at fault.
         *
         * @return its key, for example {@code daylight.latitude}
         */
        public String key() {
            return key;
        }
    }

    /**
     * Checks a set of values and says whether the gate would be on.
     *
     * @param values the raw values by key; a key may be missing or null, which reads as not set
     * @return the active settings, or empty when the gate is off
     * @throws Invalid naming the first bad setting when the gate is on and the settings are not valid, or when
     *     {@code daylight.enabled} is neither true nor false
     */
    public static Optional<DaylightSettings.Active> parse(Map<String, String> values) {
        String enabled = trim(values.get(ENABLED));
        if (enabled.isEmpty() || "false".equalsIgnoreCase(enabled)) {
            return Optional.empty();
        }
        if (!"true".equalsIgnoreCase(enabled)) {
            throw new Invalid(ENABLED, "must be true or false", null);
        }
        return Optional.of(new DaylightSettings.Active(number(values, LATITUDE, MAX_LATITUDE),
                number(values, LONGITUDE, MAX_LONGITUDE), Duration.ofMinutes(offsetMinutes(values)), zone(values)));
    }

    /**
     * The values to save for the dashboard's form: trimmed, a missing one as empty, with {@code enabled} as
     * {@code true} or {@code false}. Fails with {@link Invalid} on what {@link #parse} fails on, and also,
     * on or off, on any value that is not a single line or is not made only of the characters its setting needs (a
     * decimal number, digits, a zone id of letters, digits and {@code / _ + -}), so nothing that the properties
     * syntax would read as more than the value (a line break, a trailing backslash, a separator) is ever saved.
     *
     * @param enabled   whether the gate is on; null is refused
     * @param latitude  the latitude, as typed
     * @param longitude the longitude, as typed
     * @param offset    the offset in minutes, as typed
     * @param zone      the zone id, as typed
     * @return the five keys with the values to write
     * @throws Invalid naming the first bad setting
     */
    public static Map<String, String> checkedUpdates(Boolean enabled, String latitude, String longitude,
            String offset, String zone) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put(ENABLED, String.valueOf(enabled));
        values.put(LATITUDE, trim(latitude));
        values.put(LONGITUDE, trim(longitude));
        values.put(OFFSET, trim(offset));
        values.put(ZONE, trim(zone));
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (entry.getValue().chars().anyMatch(Character::isISOControl)) {
                throw new Invalid(entry.getKey(), "must be a single line", null);
            }
        }
        requireFormat(values);
        parse(values);
        return values;
    }

    /**
     * What a value may be made of, whether the gate is on or off, so that nothing written to the settings file can
     * mean anything to the properties syntax (a trailing backslash would join the next line to it; {@code =},
     * {@code :}, {@code #} and {@code !} and spaces inside a value are not needed by any valid value). An empty value
     * is "not set" and always passes; whether a value is required, or in range, is {@link #parse}'s question and is
     * asked only when the gate is on.
     */
    private static void requireFormat(Map<String, String> values) {
        requireMatch(values, LATITUDE, DECIMAL, "is not a number");
        requireMatch(values, LONGITUDE, DECIMAL, "is not a number");
        requireMatch(values, OFFSET, DIGITS, offsetProblem());
        String zone = values.get(ZONE);
        if (zone.length() > MAX_ZONE_LENGTH || !zone.isEmpty() && !ZONE_CHARS.matcher(zone).matches()) {
            throw new Invalid(ZONE, "is not a time zone", null);
        }
    }

    private static void requireMatch(Map<String, String> values, String key, Pattern pattern, String problem) {
        String value = values.get(key);
        if (!value.isEmpty() && !pattern.matcher(value).matches()) {
            throw new Invalid(key, problem, null);
        }
    }

    private static double number(Map<String, String> values, String key, double limit) {
        String value = trim(values.get(key));
        double parsed;
        try {
            parsed = Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new Invalid(key, value.isEmpty() ? "is required" : "is not a number", e);
        }
        if (parsed < -limit || parsed > limit || Double.isNaN(parsed)) {
            throw new Invalid(key, "must be between " + -limit + " and " + limit, null);
        }
        return parsed;
    }

    private static int offsetMinutes(Map<String, String> values) {
        String value = trim(values.get(OFFSET));
        if (value.isEmpty()) {
            return 0;
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed >= 0 && parsed <= MAX_OFFSET_MINUTES) {
                return parsed;
            }
        } catch (NumberFormatException e) {
            throw new Invalid(OFFSET, offsetProblem(), e);
        }
        throw new Invalid(OFFSET, offsetProblem(), null);
    }

    private static String offsetProblem() {
        return "must be a whole number from 0 to " + MAX_OFFSET_MINUTES;
    }

    private static ZoneId zone(Map<String, String> values) {
        String value = trim(values.get(ZONE));
        try {
            return ZoneId.of(value.isEmpty() ? DEFAULT_ZONE : value);
        } catch (DateTimeException e) {
            throw new Invalid(ZONE, "is not a time zone", e);
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
