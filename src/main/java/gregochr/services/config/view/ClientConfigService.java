package gregochr.services.config.view;

import gregochr.services.config.ConfigService;
import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexMediaTypeConfig;
import gregochr.lights.LightingSettings;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the {@link ClientConfig} from the live, hot-reloaded state (not the properties file), so a snapshot taken
 * right after a save already shows the new values.
 */
@Service
public class ClientConfigService {
    private final ConfigService configService;
    private final LightingSettings lightingSettings;
    private final PlexCommandConfig plexCommandConfig;

    /**
     * Creates the service over the live configuration sources.
     *
     * @param configService supplies the Hue integration flag
     * @param lightingSettings supplies the start and stop scenes
     * @param plexCommandConfig supplies which Plex commands are enabled per media type
     */
    public ClientConfigService(ConfigService configService, LightingSettings lightingSettings,
            PlexCommandConfig plexCommandConfig) {
        this.configService = configService;
        this.lightingSettings = lightingSettings;
        this.plexCommandConfig = plexCommandConfig;
    }

    /**
     * Captures the current client configuration: the Hue flag, the start and stop scenes, and for each Plex media
     * type which of play, resume, stop, pause and scrobble are enabled.
     *
     * @return a new snapshot of the live settings
     */
    public ClientConfig snapshot() {
        Map<String, Map<String, Boolean>> plexCommands = new LinkedHashMap<>();
        for (PlexMediaType mediaType : PlexMediaType.values()) {
            plexCommands.put(mediaType.getType(), commands(mediaType, plexCommandConfig.getConfig(mediaType)));
        }
        return new ClientConfig(configService.isHueIntegrationEnabled(),
                new ClientConfig.Scenes(lightingSettings.getStartScene(), lightingSettings.getStopScene()),
                plexCommands);
    }

    private static Map<String, Boolean> commands(PlexMediaType mediaType, PlexMediaTypeConfig config) {
        String prefix = "plex." + mediaType.getType() + "-";
        Map<String, Boolean> commands = new LinkedHashMap<>();
        commands.put(prefix + "play-enabled", config.playEnabled());
        commands.put(prefix + "resume-enabled", config.resumeEnabled());
        commands.put(prefix + "stop-enabled", config.stopEnabled());
        commands.put(prefix + "pause-enabled", config.pauseEnabled());
        commands.put(prefix + "scrobble-enabled", config.scrobbleEnabled());
        return commands;
    }
}
