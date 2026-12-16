package gregochr.support;

import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexMediaTypeConfig;
import gregochr.lights.DaylightGate;
import gregochr.lights.LightingSettings;
import gregochr.services.config.ConfigService;
import gregochr.services.config.view.ClientConfigService;

import java.util.Map;

/** A real {@link ClientConfigService} for tests whose subject is one slice of the config. */
public final class ClientConfigServices {
    private ClientConfigServices() {
    }

    /**
     * The service over fixed scenes, every Plex switch off, and the given gate.
     *
     * @param configService the Hue switch
     * @param gate          the daylight gate
     * @return the service
     */
    public static ClientConfigService over(ConfigService configService, DaylightGate gate) {
        return new ClientConfigService(configService, new LightingSettings("rooms/lounge", "a", "b"),
                new PlexCommandConfig(Map.of(PlexMediaType.MOVIE,
                        new PlexMediaTypeConfig(false, false, false, false, false))), gate);
    }
}
