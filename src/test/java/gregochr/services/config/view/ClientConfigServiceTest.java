package gregochr.services.config.view;

import gregochr.services.config.ConfigService;
import gregochr.services.config.PropertiesUpdatedEvent;
import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexMediaTypeConfig;
import gregochr.lights.DaylightGate;
import gregochr.lights.DaylightSettings;
import gregochr.lights.LightingSettings;
import gregochr.lights.SunTimes;
import gregochr.support.DaylightGates;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Client Config Service Tests")
public class ClientConfigServiceTest {

    private static final JsonMapper MAPPER =
            JsonMapper.builder().disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();

    /** The same sun every day: sunrise 06:30 and sunset 18:10 local; when {@code fails}, sunrise throws. */
    private static final class FixedDay implements SunTimes {
        private final boolean fails;

        FixedDay(boolean fails) {
            this.fails = fails;
        }

        @Override
        public LocalDateTime sunrise(double latitude, double longitude, LocalDate date, ZoneId zone) {
            if (fails) {
                throw new IllegalStateException("no sun");
            }
            return date.atTime(6, 30);
        }

        @Override
        public LocalDateTime sunset(double latitude, double longitude, LocalDate date, ZoneId zone) {
            return date.atTime(18, 10);
        }
    }

    private ConfigService configService;
    private LightingSettings lightingSettings;
    private PlexCommandConfig plexCommandConfig;
    private ClientConfigService service;
    private final MutableClock clock = new MutableClock();

    @BeforeEach
    public void setUp() {
        configService = new ConfigService();
        lightingSettings = mock(LightingSettings.class);
        when(lightingSettings.getStartScene()).thenReturn("start-id");
        when(lightingSettings.getStopScene()).thenReturn("stop-id");
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.MOVIE, new PlexMediaTypeConfig(true, true, false, false, true));
        configs.put(PlexMediaType.EPISODE, new PlexMediaTypeConfig(false, false, true, true, false));
        plexCommandConfig = new PlexCommandConfig(configs);
        service = new ClientConfigService(configService, lightingSettings, plexCommandConfig, DaylightGates.off());
    }

    private ClientConfigService serviceWith(DaylightSettings settings, boolean sunFails, String instant) {
        clock.set(Instant.parse(instant));
        return new ClientConfigService(configService, lightingSettings, plexCommandConfig,
                new DaylightGate(settings, new FixedDay(sunFails), clock));
    }

    private static String json(Object value) {
        return MAPPER.writeValueAsString(value);
    }

    @DisplayName("The snapshot serialises to exactly the documented shape, with all five media types in order")
    @Test
    public void snapshotShape() {
        assertEquals("{\"hueIntegrationEnabled\":true,\"scenes\":{\"start\":\"start-id\",\"stop\":\"stop-id\"},"
                + "\"plexCommands\":{"
                + "\"movie\":{\"plex.movie-play-enabled\":true,\"plex.movie-resume-enabled\":true,"
                + "\"plex.movie-stop-enabled\":false,\"plex.movie-pause-enabled\":false,"
                + "\"plex.movie-scrobble-enabled\":true},"
                + "\"episode\":{\"plex.episode-play-enabled\":false,\"plex.episode-resume-enabled\":false,"
                + "\"plex.episode-stop-enabled\":true,\"plex.episode-pause-enabled\":true,"
                + "\"plex.episode-scrobble-enabled\":false},"
                + "\"clip\":{\"plex.clip-play-enabled\":false,\"plex.clip-resume-enabled\":false,"
                + "\"plex.clip-stop-enabled\":false,\"plex.clip-pause-enabled\":false,"
                + "\"plex.clip-scrobble-enabled\":false},"
                + "\"track\":{\"plex.track-play-enabled\":false,\"plex.track-resume-enabled\":false,"
                + "\"plex.track-stop-enabled\":false,\"plex.track-pause-enabled\":false,"
                + "\"plex.track-scrobble-enabled\":false},"
                + "\"photo\":{\"plex.photo-play-enabled\":false,\"plex.photo-resume-enabled\":false,"
                + "\"plex.photo-stop-enabled\":false,\"plex.photo-pause-enabled\":false,"
                + "\"plex.photo-scrobble-enabled\":false}},"
                + "\"daylight\":{\"enabled\":false,\"latitude\":\"\",\"longitude\":\"\",\"offsetMinutes\":\"\","
                + "\"zone\":\"\",\"state\":\"off\",\"problem\":null,\"sun\":null},\"revision\":null}",
                json(service.snapshot()));
    }

    @DisplayName("The snapshot follows the Hue integration switch")
    @Test
    public void followsHueSwitch() {
        configService.setHueIntegrationEnabled(false);

        assertFalse(service.snapshot().hueIntegrationEnabled());
    }

    @DisplayName("The snapshot reads the live state: a hot-reloaded media type and scene show immediately")
    @Test
    public void readsLiveState() {
        plexCommandConfig.updateMediaType(PlexMediaType.CLIP, new PlexMediaTypeConfig(true, true, true, true, true));
        when(lightingSettings.getStartScene()).thenReturn("new-start");

        ClientConfig snapshot = service.snapshot();

        assertEquals(true, snapshot.plexCommands().get("clip").get("plex.clip-scrobble-enabled"));
        assertEquals("new-start", snapshot.scenes().start());
    }

    @DisplayName("A gate that is on shows its saved values, today's sun with the offset applied, and light now")
    @Test
    public void daylightOnShowsTheSun() {
        ClientConfig.Daylight daylight = serviceWith(new DaylightSettings("true", "10.5", "-20.5", "30", "Asia/Tokyo"),
                false, "2024-03-15T03:00:00Z").snapshot().daylight();

        assertEquals("{\"enabled\":true,\"latitude\":\"10.5\",\"longitude\":\"-20.5\",\"offsetMinutes\":\"30\","
                + "\"zone\":\"Asia/Tokyo\",\"state\":\"on\",\"problem\":null,"
                + "\"sun\":{\"sunrise\":\"06:30\",\"sunset\":\"18:10\",\"lightFrom\":\"07:00\","
                + "\"lightUntil\":\"17:40\",\"daylightNow\":true}}", json(daylight));
    }

    @DisplayName("The same gate says dark now once the clock passes sunset minus the offset, still showing the sun")
    @Test
    public void darkNowStillShowsTheSun() {
        // 17:45 in Tokyo is 08:45Z: after lightUntil (17:40) and before sunset (18:10).
        ClientConfig.Daylight daylight = serviceWith(new DaylightSettings("true", "10.5", "-20.5", "30", "Asia/Tokyo"),
                false, "2024-03-15T08:45:00Z").snapshot().daylight();

        assertEquals("on", daylight.state());
        assertFalse(daylight.sun().daylightNow());
        assertEquals("17:40", daylight.sun().lightUntil());
    }

    @DisplayName("A gate that is off shows its saved values and no sun, and never asks for the sun's times")
    @Test
    public void daylightOffShowsNoSun() {
        ClientConfig.Daylight daylight = serviceWith(new DaylightSettings("false", "10.5", "-20.5", "", ""),
                true, "2024-03-15T12:00:00Z").snapshot().daylight();

        assertEquals("{\"enabled\":false,\"latitude\":\"10.5\",\"longitude\":\"-20.5\",\"offsetMinutes\":\"\","
                + "\"zone\":\"\",\"state\":\"off\",\"problem\":null,\"sun\":null}", json(daylight));
    }

    @DisplayName("A gate that is switched on with a bad value is off because of the problem, which never echoes it")
    @Test
    public void daylightInvalidIsOffBecause() {
        ClientConfig.Daylight daylight = serviceWith(new DaylightSettings("true", "99", "-20.5", "", ""),
                true, "2024-03-15T12:00:00Z").snapshot().daylight();

        assertTrue(daylight.enabled());
        assertEquals("off", daylight.state());
        assertEquals("daylight.latitude must be between -65.0 and 65.0", daylight.problem());
        assertNull(daylight.sun());
    }

    @DisplayName("A saved switch that is neither true nor false reads as not enabled, with the problem named")
    @Test
    public void daylightGarbageSwitch() {
        ClientConfig.Daylight daylight = serviceWith(new DaylightSettings("yes", "10.5", "-20.5", "", ""),
                true, "2024-03-15T12:00:00Z").snapshot().daylight();

        assertFalse(daylight.enabled());
        assertEquals("daylight.enabled must be true or false", daylight.problem());
    }

    @DisplayName("When the sun's times cannot be told the gate is still on, and shows no sun (it fails open)")
    @Test
    public void daylightFailsOpenShowsNoSun() {
        ClientConfig.Daylight daylight = serviceWith(new DaylightSettings("true", "10.5", "-20.5", "", ""),
                true, "2024-03-15T12:00:00Z").snapshot().daylight();

        assertEquals("on", daylight.state());
        assertNull(daylight.problem());
        assertNull(daylight.sun());
    }

    @DisplayName("A hot-reloaded daylight setting shows in the next snapshot")
    @Test
    public void daylightReloadShowsImmediately() {
        DaylightSettings settings = new DaylightSettings("", "", "", "", "");
        ClientConfigService live = serviceWith(settings, false, "2024-03-15T12:00:00Z");
        assertEquals("off", live.snapshot().daylight().state());

        settings.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("daylight.enabled", "true",
                "daylight.latitude", "10.5", "daylight.longitude", "20.5", "daylight.offset-minutes", "0",
                "daylight.zone", "UTC")));

        ClientConfig.Daylight daylight = live.snapshot().daylight();
        assertEquals("on", daylight.state());
        assertEquals("UTC", daylight.zone());
        assertTrue(daylight.sun().daylightNow());
    }
}
