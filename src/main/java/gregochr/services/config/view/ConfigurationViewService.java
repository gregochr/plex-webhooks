package gregochr.services.config.view;

import gregochr.services.config.ConfigurationViewFormatter;
import gregochr.services.config.ConfigurationViewSection;
import gregochr.services.config.IntervalSettings;
import gregochr.services.config.PropertiesRepository;
import gregochr.services.config.PropertiesUpdatedEvent;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads the settings file for the configuration page, saves edits to it and validates the values the
 * configuration endpoints may write. A save publishes a {@link PropertiesUpdatedEvent} so running components
 * reload.
 */
@Service
public class ConfigurationViewService {

    private static final Set<String> VALID_MEDIA_TYPES = Arrays.stream(PlexMediaType.values())
            .map(PlexMediaType::getType)
            .collect(Collectors.toUnmodifiableSet());
    private static final Set<String> VALID_SCENE_KEYS = Set.of("hue.start-scene", "hue.stop-scene");
    private static final Set<String> VALID_PROPERTY_KEYS = Set.of("sse.heartbeat-interval", "hue.status-interval",
            "hue.scene-catalog-interval", "dirigera.status-interval");

    private static final Pattern SCENE_ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final PropertiesRepository repository;
    private final ConfigurationViewFormatter formatter;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Creates the service.
     *
     * @param repository reads and writes the settings file
     * @param formatter turns raw entries into display sections
     * @param eventPublisher publishes {@link PropertiesUpdatedEvent} after a save
     */
    public ConfigurationViewService(PropertiesRepository repository, ConfigurationViewFormatter formatter,
                                    ApplicationEventPublisher eventPublisher) {
        this.repository = repository;
        this.formatter = formatter;
        this.eventPublisher = eventPublisher;
    }

    public List<ConfigurationViewSection> getConfigurationSections() {
        return formatter.buildSections(repository.readAllEntries());
    }

    /**
     * Writes the updates to the settings file, then publishes {@link PropertiesUpdatedEvent}. Synchronized around
     * both, because a save reads the whole file and rewrites it: two concurrent saves would otherwise each start
     * from the same text, and the second rewrite would lose the first one's change.
     *
     * @throws IllegalArgumentException if a key or a value would inject a line into the file (the repository
     *     refuses it; the handlers' whitelists and scene-id pattern keep it from getting this far)
     */
    public synchronized void saveProperties(Map<String, String> updates) throws IOException {
        repository.saveProperties(updates, repository.resolvePropertiesPath());
        eventPublisher.publishEvent(new PropertiesUpdatedEvent(this, updates));
    }

    /**
     * Checks a value for a whitelisted property key. Interval keys must be a whole number of milliseconds
     * in [{@value IntervalSettings#MIN_INTERVAL_MS}, {@value IntervalSettings#MAX_INTERVAL_MS}]; other keys have no
     * value constraint.
     */
    public boolean isValidPropertyValue(String key, String value) {
        if (!VALID_PROPERTY_KEYS.contains(key)) {
            return true;
        }
        return IntervalSettings.parseIntervalMs(value) != null;
    }

    /**
     * Checks whether a media type is one Plex sends, such as {@code movie} or {@code episode}.
     *
     * @param mediaType the type to check
     * @return true if it is a known {@link PlexMediaType} type
     */
    public boolean isValidMediaType(String mediaType) {
        return VALID_MEDIA_TYPES.contains(mediaType);
    }

    /**
     * The only keys a Plex command save may write for a media type: one {@code -enabled} flag per Plex event.
     *
     * @param mediaType a valid media type such as {@code movie}
     * @return the exact keys, e.g. {@code plex.movie-play-enabled}
     */
    public static Set<String> plexCommandKeys(String mediaType) {
        return Arrays.stream(PlexEvent.values())
                .map(event -> "plex." + mediaType + "-" + event.name().toLowerCase(Locale.ROOT) + "-enabled")
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Checks a hue-service scene key ({@code lounge_relax}); letters, digits, hyphen and underscore, and nothing else
     * (in particular no line break) may reach the settings file.
     */
    public boolean isValidSceneId(String sceneId) {
        return sceneId != null && SCENE_ID_PATTERN.matcher(sceneId).matches();
    }

    /**
     * Checks whether a key is one of the two scene settings, {@code hue.start-scene} or {@code hue.stop-scene}.
     *
     * @param key the property key to check
     * @return true if the key is a scene setting
     */
    public boolean isValidSceneKey(String key) {
        return VALID_SCENE_KEYS.contains(key);
    }

    public Set<String> getValidPropertyKeys() {
        return VALID_PROPERTY_KEYS;
    }
}
