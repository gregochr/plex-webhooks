package gregochr.commands;

import gregochr.services.config.BooleanProperties;
import gregochr.services.config.PropertiesUpdatedEvent;
import org.springframework.context.event.EventListener;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The per-media-type switches that say which Plex events may change the lights. It starts from the application
 * properties and follows later changes to them.
 */
public class PlexCommandConfig {
    private final Map<PlexMediaType, PlexMediaTypeConfig> configs;

    /**
     * Creates the config from a starting set of rules; the map is copied.
     *
     * @param configs the rules for each media type
     */
    public PlexCommandConfig(Map<PlexMediaType, PlexMediaTypeConfig> configs) {
        this.configs = new ConcurrentHashMap<>(configs);
    }

    /**
     * Says whether an event on a media type is switched on.
     *
     * @param event the Plex event
     * @param mediaType the media type, may be null
     * @return true only if the media type is known, has rules, and its rule for the event is on
     */
    public boolean isCommandEnabled(PlexEvent event, PlexMediaType mediaType) {
        if (mediaType == null) {
            return false;
        }
        PlexMediaTypeConfig config = configs.get(mediaType);
        return config != null && config.isEventEnabled(event);
    }

    /** The current rules for a media type; all off if none are configured. */
    public PlexMediaTypeConfig getConfig(PlexMediaType mediaType) {
        return configs.getOrDefault(mediaType, new PlexMediaTypeConfig(false, false, false, false, false));
    }

    /**
     * Replaces the rules for a media type.
     *
     * @param mediaType the media type
     * @param config its new rules
     */
    public void updateMediaType(PlexMediaType mediaType, PlexMediaTypeConfig config) {
        configs.put(mediaType, config);
    }

    /**
     * Applies changed {@code plex.<type>-<event>-enabled} properties. A media type with no changed key keeps its
     * rules; for one with a changed key, keys not in the update keep their current value.
     *
     * @param event the properties-updated event carrying the changed keys and values
     */
    @EventListener
    public void onPropertiesUpdated(PropertiesUpdatedEvent event) {
        Map<String, String> updates = event.getUpdatedProperties();
        for (PlexMediaType mediaType : PlexMediaType.values()) {
            String prefix = "plex." + mediaType.getType() + "-";
            boolean hasUpdates = updates.keySet().stream().anyMatch(k -> k.startsWith(prefix));
            if (hasUpdates) {
                PlexMediaTypeConfig current = configs.getOrDefault(mediaType,
                        new PlexMediaTypeConfig(false, false, false, false, false));
                configs.put(mediaType, new PlexMediaTypeConfig(
                        BooleanProperties.parse(updates.getOrDefault(
                                prefix + "play-enabled", String.valueOf(current.playEnabled()))),
                        BooleanProperties.parse(updates.getOrDefault(
                                prefix + "resume-enabled", String.valueOf(current.resumeEnabled()))),
                        BooleanProperties.parse(updates.getOrDefault(
                                prefix + "stop-enabled", String.valueOf(current.stopEnabled()))),
                        BooleanProperties.parse(updates.getOrDefault(
                                prefix + "pause-enabled", String.valueOf(current.pauseEnabled()))),
                        BooleanProperties.parse(updates.getOrDefault(
                                prefix + "scrobble-enabled", String.valueOf(current.scrobbleEnabled())))
                ));
            }
        }
    }
}
