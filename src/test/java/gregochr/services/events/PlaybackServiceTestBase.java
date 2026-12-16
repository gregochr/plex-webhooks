package gregochr.services.events;

import gregochr.support.DaylightGates;
import gregochr.services.events.model.NowPlaying;
import gregochr.services.events.model.PlaybackEvent;
import gregochr.commands.execution.PlexCommand;
import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexMediaTypeConfig;
import gregochr.commands.PlexOutcome;
import gregochr.lights.PlaybackLights;
import gregochr.services.config.ConfigService;
import gregochr.services.plex.dto.PlexMetadataDto;
import gregochr.services.plex.dto.PlexPayloadDto;
import gregochr.services.plex.dto.PlexPlayerDto;
import gregochr.services.sse.SseService;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import static gregochr.support.TestClocks.FIXED;
import static org.mockito.Mockito.mock;

/**
 * The fixture the PlaybackService tests share: a service over mocked lights, a fixed clock and a real history.
 */
abstract class PlaybackServiceTestBase {

    final ArgumentCaptor<PlaybackEvent> eventCaptor = ArgumentCaptor.forClass(PlaybackEvent.class);

    final ArgumentCaptor<NowPlaying> nowPlayingCaptor = ArgumentCaptor.forClass(NowPlaying.class);

    PlaybackLights playbackLights;

    SseService sseService;

    ConfigService configService;

    PlaybackHistory history;

    PlaybackService service;

    /** FIXED is 2024-03-15T12:00:00Z: 1710504000000 ms, so ids start at that times 1000. */
    static final long FIRST_ID = 1_710_504_000_000_000L;

    static final String RAW = "{\"event\":\"media.play\",\"Account\":{\"title\":\"alice\"},"
            + "\"Player\":{\"title\":\"Living Room TV\",\"publicAddress\":\"203.0.113.42\"},"
            + "\"Metadata\":{\"type\":\"episode\",\"title\":\"Cold Open\",\"grandparentTitle\":\"Slow Horses\","
            + "\"parentIndex\":4,\"index\":2,\"year\":2025,\"thumb\":\"/x\"}}";

    @BeforeEach
    public void setUp() {
        playbackLights = mock(PlaybackLights.class, invocation -> PlexOutcome.of(PlexOutcome.Kind.FAILED));
        sseService = mock(SseService.class);
        configService = new ConfigService();
        history = new PlaybackHistory();
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.MOVIE, new PlexMediaTypeConfig(true, true, true, true, false));
        configs.put(PlexMediaType.EPISODE, new PlexMediaTypeConfig(true, true, true, true, true));
        service = new PlaybackService(playbackLights, configService, new PlexCommandConfig(configs),
                DaylightGates.off(),
                sseService, new PlexPayloadSanitizer(), history, FIXED, Optional.empty());
    }

    static PlexPayloadDto episodePayload(String event) {
        return new PlexPayloadDto(event,
                new PlexMetadataDto("Cold Open", 2700000, "episode", "Slow Horses", 4, 2, 2025),
                new PlexPlayerDto("Living Room TV"));
    }

    static PlexCommand episodeCommand(PlexEvent event) {
        return new PlexCommand(event, "Cold Open", 2700000, PlexMediaType.EPISODE);
    }

    PlaybackService serviceWith(MutableClock clock, Optional<PlaybackHistoryWriter> writer) {
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.EPISODE, new PlexMediaTypeConfig(true, true, true, true, true));
        return new PlaybackService(playbackLights, configService, new PlexCommandConfig(configs),
                DaylightGates.off(), sseService,
                new PlexPayloadSanitizer(), history, clock, writer);
    }
}
