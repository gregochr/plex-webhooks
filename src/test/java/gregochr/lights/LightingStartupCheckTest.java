package gregochr.lights;

import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexMediaTypeConfig;
import gregochr.services.config.ConfigService;
import gregochr.support.LogCapture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Lighting Startup Check Tests")
public class LightingStartupCheckTest {

    private static PlexCommandConfig config(boolean movieScrobble) {
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.MOVIE, new PlexMediaTypeConfig(true, true, true, true, movieScrobble));
        return new PlexCommandConfig(configs);
    }

    private static ConfigService hue(boolean enabled) {
        ConfigService configService = new ConfigService();
        configService.setHueIntegrationEnabled(enabled);
        return configService;
    }

    @DisplayName("Hue on with the movie scrobble rule off warns that the room will not fade back")
    @Test
    public void warnsWhenTheCreditsRuleIsOff() {
        try (LogCapture log = new LogCapture(LightingStartupCheck.class)) {
            new LightingStartupCheck(hue(true), config(false)).check();

            assertEquals(1, log.warnings().size());
            assertTrue(log.warnings().get(0).contains("plex.movie-scrobble-enabled"));
        }
    }

    @DisplayName("Hue on with the movie scrobble rule on says nothing")
    @Test
    public void quietWhenTheCreditsRuleIsOn() {
        try (LogCapture log = new LogCapture(LightingStartupCheck.class)) {
            new LightingStartupCheck(hue(true), config(true)).check();

            assertEquals(0, log.warnings().size());
        }
    }

    @DisplayName("With Hue off the scrobble rule does not matter, so nothing is said")
    @Test
    public void quietWhenHueIsOff() {
        try (LogCapture log = new LogCapture(LightingStartupCheck.class)) {
            new LightingStartupCheck(hue(false), config(false)).check();

            assertEquals(0, log.warnings().size());
        }
    }
}
