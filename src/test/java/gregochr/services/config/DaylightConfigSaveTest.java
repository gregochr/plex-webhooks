package gregochr.services.config;

import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexMediaTypeConfig;
import gregochr.controllers.ConfigController;
import gregochr.lights.DaylightGate;
import gregochr.lights.DaylightSettings;
import gregochr.lights.LightingSettings;
import gregochr.lights.SunTimes;
import gregochr.services.config.view.ClientConfig;
import gregochr.services.config.view.ClientConfigService;
import gregochr.services.config.view.ConfigurationViewService;
import gregochr.services.sse.SseService;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code PUT /api/config/daylight} through the real controller, view service, repository, settings and gate: what
 * lands in the file, what the live gate does with it, and that nothing but the five values can be written.
 */
@DisplayName("Daylight settings save")
public class DaylightConfigSaveTest {

    private static final String GOOD_BODY = "{\"enabled\":true,\"latitude\":\"10.5\",\"longitude\":\"-20.5\","
            + "\"offsetMinutes\":\"30\",\"zone\":\"Asia/Tokyo\"}";

    /** Sunrise 06:30 and sunset 18:10 local, every day. */
    private static final class FixedDay implements SunTimes {
        @Override
        public LocalDateTime sunrise(double latitude, double longitude, LocalDate date, ZoneId zone) {
            return date.atTime(6, 30);
        }

        @Override
        public LocalDateTime sunset(double latitude, double longitude, LocalDate date, ZoneId zone) {
            return date.atTime(18, 10);
        }
    }

    private MockMvc mockMvc;
    private Path file;
    private String original;
    private SseService sseService;
    private DaylightSettings settings;
    private DaylightGate gate;

    @BeforeEach
    public void setUp(@TempDir Path dir) throws IOException {
        file = dir.resolve("application.properties");
        Files.write(file, List.of("# Hue", "hue.application-key=FAKE-KEY-DO-NOT-STORE", "# Daylight",
                "daylight.enabled=false", "daylight.latitude=0.0", "sse.heartbeat-interval=10000"));
        original = Files.readString(file);
        PropertiesRepository repository = new PropertiesRepository(new MockEnvironment(),
                new FileSystemResource(file));
        settings = new DaylightSettings("false", "0.0", "", "", "");
        MutableClock clock = new MutableClock();
        // 12:00 in Tokyo: 03:00Z.
        clock.set(Instant.parse("2024-03-15T03:00:00Z"));
        gate = new DaylightGate(settings, new FixedDay(), clock);
        ApplicationEventPublisher publisher = event -> settings.onPropertiesUpdated((PropertiesUpdatedEvent) event);
        ConfigurationViewService viewService = new ConfigurationViewService(repository,
                new ConfigurationViewFormatter(), publisher);
        ConfigService configService = new ConfigService();
        PlexCommandConfig plexCommandConfig = new PlexCommandConfig(Map.of(PlexMediaType.MOVIE,
                new PlexMediaTypeConfig(false, false, false, false, false)));
        sseService = mock(SseService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new ConfigController(configService, sseService, viewService,
                new ClientConfigService(configService, new LightingSettings("rooms/lounge", "a", "b"),
                        plexCommandConfig, gate))).build();
    }

    private String lines() throws IOException {
        return Files.readString(file);
    }

    @DisplayName("A good save writes all five keys over their lines, keeps every other line, and the live gate "
            + "uses them at once")
    @Test
    public void testSaveWritesAndReloads() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON).content(GOOD_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.daylight.enabled").value(true))
                .andExpect(jsonPath("$.daylight.state").value("on"))
                .andExpect(jsonPath("$.daylight.problem").doesNotExist())
                .andExpect(jsonPath("$.daylight.latitude").value("10.5"))
                .andExpect(jsonPath("$.daylight.longitude").value("-20.5"))
                .andExpect(jsonPath("$.daylight.offsetMinutes").value("30"))
                .andExpect(jsonPath("$.daylight.zone").value("Asia/Tokyo"))
                .andExpect(jsonPath("$.daylight.sun.sunrise").value("06:30"))
                .andExpect(jsonPath("$.daylight.sun.sunset").value("18:10"))
                .andExpect(jsonPath("$.daylight.sun.lightFrom").value("07:00"))
                .andExpect(jsonPath("$.daylight.sun.lightUntil").value("17:40"))
                .andExpect(jsonPath("$.daylight.sun.daylightNow").value(true));

        assertEquals(String.join(System.lineSeparator(), "# Hue", "hue.application-key=FAKE-KEY-DO-NOT-STORE",
                "# Daylight", "daylight.enabled=true", "daylight.latitude=10.5", "sse.heartbeat-interval=10000",
                "daylight.longitude=-20.5", "daylight.offset-minutes=30", "daylight.zone=Asia/Tokyo")
                + System.lineSeparator(), lines());
        assertTrue(gate.isDaylight());
        assertEquals(30, settings.active().orElseThrow().offset().toMinutes());
    }

    @DisplayName("A good save is broadcast once, as the config the dashboards then show")
    @Test
    public void testSaveBroadcasts() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON).content(GOOD_BODY))
                .andExpect(status().isOk());

        ArgumentCaptor<ClientConfig> sent = ArgumentCaptor.forClass(ClientConfig.class);
        verify(sseService, times(1)).broadcastConfig(sent.capture());
        assertEquals("on", sent.getValue().daylight().state());
        assertEquals("10.5", sent.getValue().daylight().latitude());
    }

    @DisplayName("GET /api/config then shows what was saved")
    @Test
    public void testGetShowsTheSave() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON).content(GOOD_BODY))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/config"))
                .andExpect(jsonPath("$.daylight.state").value("on"))
                .andExpect(jsonPath("$.daylight.zone").value("Asia/Tokyo"))
                .andExpect(jsonPath("$.daylight.sun.daylightNow").value(true));
    }

    @DisplayName("Switching it off with no coordinates is saved, and the gate is off")
    @Test
    public void testSaveOffWithNothing() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON).content(GOOD_BODY));

        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.daylight.enabled").value(false))
                .andExpect(jsonPath("$.daylight.state").value("off"))
                .andExpect(jsonPath("$.daylight.latitude").value(""));

        assertTrue(lines().contains("daylight.enabled=false" + System.lineSeparator()));
        assertTrue(lines().contains("daylight.latitude=" + System.lineSeparator()), lines());
        assertFalse(gate.isDaylight());
    }

    @DisplayName("Numbers in the body are read as the text they are")
    @Test
    public void testNumbersAreAccepted() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"latitude\":10.5,\"longitude\":-20.5,\"offsetMinutes\":30,"
                                + "\"zone\":\"UTC\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.daylight.latitude").value("10.5"))
                .andExpect(jsonPath("$.daylight.offsetMinutes").value("30"));
    }

    @DisplayName("A save of invalid values is a 400 naming the field, writes nothing and broadcasts nothing")
    @Test
    public void testInvalidWritesNothing() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"latitude\":\"BAD-CANARY\",\"longitude\":\"20.5\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("daylight.latitude"))
                .andExpect(jsonPath("$.message").value("daylight.latitude is not a number"));

        assertEquals(original, lines());
        assertFalse(settings.snapshot().values().containsValue("BAD-CANARY"));
        verifyNoInteractions(sseService);
    }

    @DisplayName("A body with no switch is a 400 naming the switch")
    @Test
    public void testMissingSwitch() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":\"10.5\",\"longitude\":\"20.5\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("daylight.enabled"));

        assertEquals(original, lines());
    }

    @DisplayName("A value with a line break cannot add a line to the file, in any field, switched on or off")
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"10.5\\napp.admin.password=EVIL", "10.5\\r\\nhue.application-key=EVIL",
            "UTC\\nx=y", "\\u0085"})
    public void testLineBreaksAreRefused(String value) throws Exception {
        for (String enabled : List.of("true", "false")) {
            for (String field : List.of("latitude", "longitude", "offsetMinutes", "zone")) {
                String body = "{\"enabled\":" + enabled + ",\"latitude\":\"10.5\",\"longitude\":\"20.5\","
                        + "\"offsetMinutes\":\"0\",\"zone\":\"UTC\",\"" + field + "\":\"" + value + "\"}";

                mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.field").value("daylight." + keyOf(field)));

                assertEquals(original, lines());
                assertFalse(lines().contains("EVIL"));
            }
        }
    }

    private static String keyOf(String field) {
        return "offsetMinutes".equals(field) ? "offset-minutes" : field;
    }

    @DisplayName("The generic properties endpoint cannot write a daylight key, so the checks above cannot be skipped")
    @Test
    public void testGenericEndpointRefusesDaylightKeys() throws Exception {
        mockMvc.perform(put("/api/config/properties").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"daylight.latitude\":\"BAD\",\"daylight.enabled\":\"true\"}"))
                .andExpect(status().isBadRequest());

        assertEquals(original, lines());
    }

    @DisplayName("Unknown fields in the body are ignored: only the five daylight keys are ever written")
    @Test
    public void testOnlyTheFiveKeysAreWritten() throws Exception {
        mockMvc.perform(put("/api/config/daylight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false,\"hue.application-key\":\"EVIL\",\"zone\":\"UTC\"}"))
                .andExpect(status().isOk());

        assertTrue(lines().contains("hue.application-key=FAKE-KEY-DO-NOT-STORE"));
        assertFalse(lines().contains("EVIL"));
    }
}
