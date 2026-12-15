package gregochr.lights;

import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.services.config.ConfigService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Warns, once at start-up, about a setting that makes the lights half work. Installs that predate hue-service have
 * {@code plex.movie-scrobble-enabled=false}: the credits event is the one that fades the room back, so with it off a
 * film ends with the room still dim.
 */
@Component
public class LightingStartupCheck {
    private static final Logger LOGGER = LogManager.getLogger(LightingStartupCheck.class);

    private final ConfigService configService;
    private final PlexCommandConfig plexCommandConfig;

    public LightingStartupCheck(ConfigService configService, PlexCommandConfig plexCommandConfig) {
        this.configService = configService;
        this.plexCommandConfig = plexCommandConfig;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void check() {
        if (configService.isHueIntegrationEnabled()
                && !plexCommandConfig.isCommandEnabled(PlexEvent.SCROBBLE, PlexMediaType.MOVIE)) {
            LOGGER.warn("[ Hue is on but plex.movie-scrobble-enabled is off: the room will not fade back to how it "
                    + "was at the credits. Turn the movie scrobble rule on. ]");
        }
    }
}
