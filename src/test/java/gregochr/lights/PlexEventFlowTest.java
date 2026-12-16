package gregochr.lights;

import gregochr.support.DaylightGates;
import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexMediaTypeConfig;
import gregochr.controllers.PlexController;
import gregochr.homecontrol.HomeControlHue;
import gregochr.homecontrol.HueResult;
import gregochr.services.config.ConfigService;
import gregochr.services.events.PlaybackHistory;
import gregochr.services.events.PlaybackService;
import gregochr.services.events.PlexPayloadSanitizer;
import gregochr.services.sse.SseService;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Recorded Plex-format payloads (the format CineFilm sends too: {@code src/test/resources/plex}) posted to
 * {@code POST /plex} as multipart {@code payload}, through the real controller, pipeline and
 * {@link PlaybackLights}; only hue-service's client is mocked.
 */
@Tag("integration")
@DisplayName("Plex events to lights, from recorded payloads")
public class PlexEventFlowTest {

    private static final String GROUP = "rooms/lounge";
    private static final String START = "lounge_film";
    private static final String STOP = "lounge_bright";
    private static final int FADE_MS = 10_000;
    private static final long LENGTH_MS = 7_200_000;
    private static final long CREDITS_MS = 6_624_000;
    private static final HueResult OK = HueResult.success(200);

    private HomeControlHue hue;
    private MockMvc mockMvc;

    private static String fixture(String name) throws IOException {
        try (InputStream in = PlexEventFlowTest.class.getResourceAsStream("/plex/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @BeforeEach
    public void setUp() {
        hue = mock(HomeControlHue.class);
        when(hue.activeScene(GROUP)).thenReturn(Optional.of(""));
        when(hue.snapshot(GROUP)).thenReturn(OK);
        when(hue.recallScene(START, FADE_MS)).thenReturn(OK);
        when(hue.recallScene(STOP, FADE_MS)).thenReturn(OK);
        when(hue.restore(GROUP, CREDITS_MS, LENGTH_MS)).thenReturn(OK);
        PlaybackLights lights = new PlaybackLights(hue, new LightingSettings(GROUP, START, STOP), new MutableClock());
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.MOVIE, new PlexMediaTypeConfig(true, true, true, true, true));
        PlaybackService service = new PlaybackService(lights, new ConfigService(), new PlexCommandConfig(configs),
                DaylightGates.off(),
                mock(SseService.class), new PlexPayloadSanitizer(), new PlaybackHistory(), new MutableClock(),
                Optional.empty());
        mockMvc = MockMvcBuilders.standaloneSetup(new PlexController(service)).build();
    }

    private void post(String fixture) throws Exception {
        mockMvc.perform(multipart("/plex").param("payload", fixture(fixture))).andExpect(status().isOk());
    }

    @DisplayName("A whole film: play dims, pause and resume swap the scenes, the credits restore, the stop is quiet")
    @Test
    public void wholeFilm() throws Exception {
        post("media-play-movie.json");
        post("media-pause-movie.json");
        post("media-resume-movie.json");
        post("media-scrobble-movie.json");
        post("media-stop-movie.json");

        InOrder order = Mockito.inOrder(hue);
        order.verify(hue).activeScene(GROUP);
        order.verify(hue).snapshot(GROUP);
        order.verify(hue).recallScene(START, FADE_MS);
        order.verify(hue).recallScene(STOP, FADE_MS);
        order.verify(hue).recallScene(START, FADE_MS);
        order.verify(hue).restore(GROUP, CREDITS_MS, LENGTH_MS);
        verifyNoMoreInteractions(hue);
    }

    @DisplayName("A second film in the same session is snapshotted afresh, not treated as the first")
    @Test
    public void anotherFilm() throws Exception {
        post("media-play-movie.json");
        post("media-play-movie-other.json");

        verify(hue, Mockito.times(2)).snapshot(GROUP);
    }

    @DisplayName("A playback that asked for no dimming touches nothing, for every one of its events")
    @Test
    public void skipFlag() throws Exception {
        post("media-play-movie-skip.json");
        post("media-scrobble-movie-skip.json");
        post("media-stop-movie-skip.json");

        verifyNoInteractions(hue);
    }

    @DisplayName("With the stop rule off a film still ends: the next play of it is snapshotted and dimmed afresh")
    @Test
    public void stopRuleOffThenRewatch() throws Exception {
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.MOVIE, new PlexMediaTypeConfig(true, true, false, true, true));
        MutableClock clock = new MutableClock();
        PlaybackLights lights = new PlaybackLights(hue, new LightingSettings(GROUP, START, STOP), clock);
        PlaybackService service = new PlaybackService(lights, new ConfigService(), new PlexCommandConfig(configs),
                DaylightGates.off(),
                mock(SseService.class), new PlexPayloadSanitizer(), new PlaybackHistory(), clock, Optional.empty());
        mockMvc = MockMvcBuilders.standaloneSetup(new PlexController(service)).build();

        post("media-play-movie.json");
        post("media-scrobble-movie.json");
        post("media-stop-movie.json");
        clock.advance(java.time.Duration.ofMillis(LENGTH_MS - CREDITS_MS + 5_000));
        post("media-play-movie.json");

        verify(hue, Mockito.times(2)).snapshot(GROUP);
        verify(hue, Mockito.times(2)).recallScene(START, FADE_MS);
        verify(hue, Mockito.never()).recallScene(STOP, FADE_MS);
    }

    @DisplayName("A stop that never arrived: the same film played the next day is dimmed afresh")
    @Test
    public void lostStopThenReplayNextDay() throws Exception {
        MutableClock clock = new MutableClock();
        PlaybackLights lights = new PlaybackLights(hue, new LightingSettings(GROUP, START, STOP), clock);
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.MOVIE, new PlexMediaTypeConfig(true, true, true, true, true));
        PlaybackService service = new PlaybackService(lights, new ConfigService(), new PlexCommandConfig(configs),
                DaylightGates.off(),
                mock(SseService.class), new PlexPayloadSanitizer(), new PlaybackHistory(), clock, Optional.empty());
        mockMvc = MockMvcBuilders.standaloneSetup(new PlexController(service)).build();

        post("media-play-movie.json");
        post("media-scrobble-movie.json");
        clock.advance(java.time.Duration.ofHours(24));
        post("media-play-movie.json");

        verify(hue, Mockito.times(2)).snapshot(GROUP);
        verify(hue, Mockito.times(2)).recallScene(START, FADE_MS);
    }

    @DisplayName("Daylight gate, as the owner will see it: a play in daylight is left alone, a pause still recalls the "
            + "stop scene, and a resume after dark dims")
    @Test
    public void daylightGate() throws Exception {
        MutableClock clock = new MutableClock();
        clock.set(java.time.Instant.parse("2024-01-15T12:00:00Z"));
        FixedSunTimes sun = new FixedSunTimes(java.time.LocalDateTime.of(2024, 1, 15, 7, 0),
                java.time.LocalDateTime.of(2024, 1, 15, 17, 0));
        DaylightGate gate = new DaylightGate(new DaylightSettings("true", "10.5", "20.5", "", ""), sun, clock);
        PlaybackLights lights = new PlaybackLights(hue, new LightingSettings(GROUP, START, STOP), clock);
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.MOVIE, new PlexMediaTypeConfig(true, true, true, true, true));
        PlaybackService service = new PlaybackService(lights, new ConfigService(), new PlexCommandConfig(configs),
                gate, mock(SseService.class), new PlexPayloadSanitizer(), new PlaybackHistory(), clock,
                Optional.empty());
        mockMvc = MockMvcBuilders.standaloneSetup(new PlexController(service)).build();

        post("media-play-movie.json");
        verifyNoInteractions(hue);

        post("media-pause-movie.json");
        verify(hue).recallScene(STOP, FADE_MS);

        clock.set(java.time.Instant.parse("2024-01-15T17:00:00Z"));
        post("media-resume-movie.json");
        verify(hue).recallScene(START, FADE_MS);
        verifyNoMoreInteractions(hue);
    }
}
