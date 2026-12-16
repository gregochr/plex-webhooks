package gregochr.services.config.view;

import gregochr.services.config.ConfigService;
import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexMediaTypeConfig;
import gregochr.lights.DaylightGate;
import gregochr.lights.DaylightRules;
import gregochr.lights.LightingSettings;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the {@link ClientConfig} from the live, hot-reloaded state (not the properties file), so a snapshot taken
 * right after a save already shows the new values.
 */
@Service
public class ClientConfigService {
    private static final DateTimeFormatter HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm");

    private final ConfigService configService;
    private final LightingSettings lightingSettings;
    private final PlexCommandConfig plexCommandConfig;
    private final DaylightGate daylightGate;

    /**
     * Creates the service over the live configuration sources.
     *
     * @param configService supplies the Hue integration flag
     * @param lightingSettings supplies the start and stop scenes
     * @param plexCommandConfig supplies which Plex commands are enabled per media type
     * @param daylightGate supplies the daylight gate's settings and today's sun
     */
    public ClientConfigService(ConfigService configService, LightingSettings lightingSettings,
            PlexCommandConfig plexCommandConfig, DaylightGate daylightGate) {
        this.configService = configService;
        this.lightingSettings = lightingSettings;
        this.plexCommandConfig = plexCommandConfig;
        this.daylightGate = daylightGate;
    }

    /**
     * Captures the current client configuration: the Hue flag, the start and stop scenes, for each Plex media
     * type which of play, resume, stop, pause and scrobble are enabled, and the daylight gate.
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
                plexCommands, daylight());
    }

    private ClientConfig.Daylight daylight() {
        DaylightGate.Report report = daylightGate.report();
        Map<String, String> values = report.settings().values();
        ClientConfig.Sun sun = report.today().map(ClientConfigService::sun).orElse(null);
        return new ClientConfig.Daylight("true".equalsIgnoreCase(values.get(DaylightRules.ENABLED)),
                values.get(DaylightRules.LATITUDE), values.get(DaylightRules.LONGITUDE),
                values.get(DaylightRules.OFFSET), values.get(DaylightRules.ZONE),
                report.settings().active().isPresent() ? "on" : "off",
                report.settings().problem().orElse(null), sun);
    }

    private static ClientConfig.Sun sun(DaylightGate.Today today) {
        return new ClientConfig.Sun(clock(today.sunrise()), clock(today.sunset()), clock(today.lightFrom()),
                clock(today.lightUntil()), today.daylightNow());
    }

    private static String clock(ZonedDateTime time) {
        return time.format(HOUR_MINUTE);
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
