package gregochr.lights;

import gregochr.services.config.PropertiesUpdatedEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The daylight gate's settings, hot-reloaded like {@link LightingSettings}: {@code daylight.enabled} (default off),
 * {@code daylight.latitude} and {@code daylight.longitude} (required when on), {@code daylight.offset-minutes}
 * (0 to 180, default 0) and {@code daylight.zone} (default {@value #DEFAULT_ZONE}).
 *
 * <p>The gate is on only when the settings are complete and valid. An invalid or missing value turns it off and logs
 * one warning per distinct set of values (naming the setting and the problem, never the value), never a startup
 * failure, so a typo cannot stop the lights working.
 */
@Component
public class DaylightSettings {
    private static final Logger LOGGER = LogManager.getLogger(DaylightSettings.class);

    /** The zone used when {@code daylight.zone} is not set. */
    static final String DEFAULT_ZONE = "Europe/London";
    /** The furthest latitude, north or south, where the calculation is reliable: beyond it the gate is off. */
    static final double MAX_LATITUDE = 65;
    /** The longest offset, in minutes. */
    static final int MAX_OFFSET_MINUTES = 180;

    private static final String ENABLED = "daylight.enabled";
    private static final String LATITUDE = "daylight.latitude";
    private static final String LONGITUDE = "daylight.longitude";
    private static final String OFFSET = "daylight.offset-minutes";
    private static final String ZONE = "daylight.zone";

    /**
     * A valid, enabled gate.
     *
     * @param latitude  degrees north, within the limit
     * @param longitude degrees east
     * @param offset    how long after sunrise and before sunset the room already counts as dark
     * @param zone      the zone the sun times are worked out in
     */
    public record Active(double latitude, double longitude, Duration offset, ZoneId zone) {
    }

    private final Map<String, String> raw = new LinkedHashMap<>();
    private volatile Optional<Active> active = Optional.empty();
    private String lastWarned;

    /**
     * Creates the settings from the configured values; each may be blank or absent.
     *
     * @param enabled   {@code daylight.enabled}
     * @param latitude  {@code daylight.latitude}
     * @param longitude {@code daylight.longitude}
     * @param offset    {@code daylight.offset-minutes}
     * @param zone      {@code daylight.zone}
     */
    public DaylightSettings(
            @Value("${daylight.enabled:}") String enabled,
            @Value("${daylight.latitude:}") String latitude,
            @Value("${daylight.longitude:}") String longitude,
            @Value("${daylight.offset-minutes:}") String offset,
            @Value("${daylight.zone:}") String zone) {
        raw.put(ENABLED, enabled);
        raw.put(LATITUDE, latitude);
        raw.put(LONGITUDE, longitude);
        raw.put(OFFSET, offset);
        raw.put(ZONE, zone);
        resolve();
    }

    /**
     * Re-reads the settings when any {@code daylight.*} key changes.
     *
     * @param event the settings that were updated
     */
    @EventListener
    public synchronized void onPropertiesUpdated(PropertiesUpdatedEvent event) {
        Map<String, String> updates = event.getUpdatedProperties();
        boolean changed = false;
        for (String key : raw.keySet()) {
            if (updates.containsKey(key)) {
                raw.put(key, updates.get(key));
                changed = true;
            }
        }
        if (changed) {
            resolve();
        }
    }

    /**
     * The gate's settings, or empty when it is off, incomplete or invalid.
     *
     * @return the active settings
     */
    public Optional<Active> active() {
        return active;
    }

    private void resolve() {
        String problem = null;
        Optional<Active> resolved = Optional.empty();
        try {
            resolved = parse();
        } catch (IllegalArgumentException e) {
            problem = e.getMessage();
        }
        active = resolved;
        String signature = String.join("\n", raw.values().stream().map(DaylightSettings::trim).toList());
        if (problem == null) {
            lastWarned = null;
        } else if (!signature.equals(lastWarned)) {
            lastWarned = signature;
            LOGGER.warn("[ The daylight gate is off, so the lights act at any time: {} ]", problem);
        }
    }

    /** The settings when the gate is on, empty when it is off; throws, naming the first bad setting, when invalid. */
    private Optional<Active> parse() {
        String enabled = trim(raw.get(ENABLED));
        if (enabled.isEmpty() || "false".equalsIgnoreCase(enabled)) {
            return Optional.empty();
        }
        if (!"true".equalsIgnoreCase(enabled)) {
            throw new IllegalArgumentException(ENABLED + " must be true or false");
        }
        return Optional.of(new Active(number(LATITUDE, -MAX_LATITUDE, MAX_LATITUDE), number(LONGITUDE, -180, 180),
                Duration.ofMinutes(offsetMinutes()), zone()));
    }

    private double number(String key, double min, double max) {
        String value = trim(raw.get(key));
        double parsed;
        try {
            parsed = Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + (value.isEmpty() ? " is required" : " is not a number"), e);
        }
        if (parsed < min || parsed > max || Double.isNaN(parsed)) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return parsed;
    }

    private int offsetMinutes() {
        String value = trim(raw.get(OFFSET));
        if (value.isEmpty()) {
            return 0;
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed >= 0 && parsed <= MAX_OFFSET_MINUTES) {
                return parsed;
            }
        } catch (NumberFormatException e) {
            LOGGER.debug("[ {} is not a whole number ]", OFFSET);
        }
        throw new IllegalArgumentException(OFFSET + " must be a whole number from 0 to " + MAX_OFFSET_MINUTES);
    }

    private ZoneId zone() {
        String value = trim(raw.get(ZONE));
        try {
            return ZoneId.of(value.isEmpty() ? DEFAULT_ZONE : value);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException(ZONE + " is not a time zone", e);
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
