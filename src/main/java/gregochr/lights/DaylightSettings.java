package gregochr.lights;

import gregochr.services.config.PropertiesUpdatedEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.ZoneId;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The daylight gate's settings, hot-reloaded like {@link LightingSettings}: {@code daylight.enabled} (default off),
 * {@code daylight.latitude} and {@code daylight.longitude} (required when on), {@code daylight.offset-minutes}
 * (0 to 180, default 0) and {@code daylight.zone} (default {@value DaylightRules#DEFAULT_ZONE}). What counts as
 * valid is {@link DaylightRules}, which the dashboard's save uses too.
 *
 * <p>The gate is on only when the settings are complete and valid. An invalid or missing value turns it off and logs
 * one warning per distinct set of values (naming the setting and the problem, never the value), never a startup
 * failure, so a typo cannot stop the lights working.
 */
@Component
public class DaylightSettings {
    private static final Logger LOGGER = LogManager.getLogger(DaylightSettings.class);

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

    /**
     * Everything the settings say at one moment, swapped in whole so a reader never sees half of a reload.
     *
     * @param values  the five saved values by key, trimmed; empty when not set
     * @param active  the settings when the gate is on, empty when it is off or not valid
     * @param problem why the gate is off when a setting is wrong (the setting and the problem, never the value)
     */
    public record Snapshot(Map<String, String> values, Optional<Active> active, Optional<String> problem) {
    }

    private final Map<String, String> raw = new LinkedHashMap<>();
    private volatile Snapshot snapshot;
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
        raw.put(DaylightRules.ENABLED, enabled);
        raw.put(DaylightRules.LATITUDE, latitude);
        raw.put(DaylightRules.LONGITUDE, longitude);
        raw.put(DaylightRules.OFFSET, offset);
        raw.put(DaylightRules.ZONE, zone);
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
        return snapshot.active();
    }

    /**
     * The saved values, whether the gate is on and, when a setting is wrong, why it is off: one consistent view.
     *
     * @return the current settings
     */
    public Snapshot snapshot() {
        return snapshot;
    }

    private void resolve() {
        Map<String, String> values = new LinkedHashMap<>();
        raw.forEach((key, value) -> values.put(key, value == null ? "" : value.trim()));
        String problem = null;
        Optional<Active> resolved = Optional.empty();
        try {
            resolved = DaylightRules.parse(values);
        } catch (DaylightRules.Invalid e) {
            problem = e.getMessage();
        }
        snapshot = new Snapshot(Collections.unmodifiableMap(values), resolved, Optional.ofNullable(problem));
        String signature = String.join("\n", values.values());
        if (problem == null) {
            lastWarned = null;
        } else if (!signature.equals(lastWarned)) {
            lastWarned = signature;
            LOGGER.warn("[ The daylight gate is off, so the lights act at any time: {} ]", problem);
        }
    }
}
