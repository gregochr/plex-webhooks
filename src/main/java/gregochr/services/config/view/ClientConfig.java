package gregochr.services.config.view;

import java.util.Map;

/**
 * The configuration a dashboard needs, in one shape for both {@code GET /api/config} and the {@code config} SSE
 * event. It is built from named fields, never from the properties file, so it cannot carry a credential.
 *
 * @param hueIntegrationEnabled whether Plex events may change the lights
 * @param scenes                the scenes activated on play and on pause or stop
 * @param plexCommands          for each media type, the per-event switches keyed as in {@code application.properties}
 *                              (for example {@code plex.movie-play-enabled})
 * @param daylight              the daylight gate's saved settings and how it is behaving now
 */
public record ClientConfig(boolean hueIntegrationEnabled, Scenes scenes,
        Map<String, Map<String, Boolean>> plexCommands, Daylight daylight) {

    /** The scene ids (Hue UUIDs, not credentials). */
    public record Scenes(String start, String stop) {
    }

    /**
     * The daylight gate. The five saved values are as saved (text, blank when not set); {@code state} and
     * {@code problem} are what the gate is actually doing, and {@code sun} is only there while it is on.
     *
     * @param enabled       whether {@code daylight.enabled} is saved as true
     * @param latitude      {@code daylight.latitude}, as saved
     * @param longitude     {@code daylight.longitude}, as saved
     * @param offsetMinutes {@code daylight.offset-minutes}, as saved
     * @param zone          {@code daylight.zone}, as saved (blank means the default zone)
     * @param state         {@code on} when the gate is working, {@code off} when it is off or cannot work
     * @param problem       why it is off when a setting is wrong (names the setting, never its value), else null
     * @param sun           today's sun and whether it is light now; null when the gate is off or the sun's times
     *                      cannot be told (it then fails open)
     */
    public record Daylight(boolean enabled, String latitude, String longitude, String offsetMinutes, String zone,
            String state, String problem, Sun sun) {
    }

    /**
     * Today's sun in the gate's zone, as {@code HH:mm}.
     *
     * @param sunrise     today's sunrise
     * @param sunset      today's sunset
     * @param lightFrom   sunrise plus the offset
     * @param lightUntil  sunset minus the offset
     * @param daylightNow whether the gate counts it as light now
     */
    public record Sun(String sunrise, String sunset, String lightFrom, String lightUntil, boolean daylightNow) {
    }
}
