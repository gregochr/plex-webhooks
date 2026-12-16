package gregochr.services.events;

import gregochr.services.events.model.PlaybackEvent;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexOutcome;
import gregochr.lights.Playback;
import gregochr.lights.PlaybackLights;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;


import java.time.Duration;
import java.util.Optional;

import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole application with a Plex webhook driven through MockMvc and only the Hue bridge controller mocked. The
 * subclasses decide what {@code spring.datasource.url} is. Excluded from PIT (it needs the embedded Postgres), but
 * part of the build gate and of JaCoCo.
 */
@Tag("integration")
@Tag("postgres")
@SpringBootTest
@AutoConfigureMockMvc
abstract class PostgresSpringTestBase {
    static final String PLAY = "{\"event\":\"media.play\",\"Metadata\":{\"type\":\"movie\",\"title\":\"Heat\","
            + "\"year\":1995,\"duration\":100},\"Player\":{\"title\":\"Den\"}}";

    @MockitoBean
    PlaybackLights playbackLights;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    PlaybackService playbackService;

    @Autowired
    PlaybackHistory history;

    /** Sends a Plex {@code media.play} for a movie to the real webhook and returns the event that was recorded. */
    PlaybackEvent play() throws Exception {
        when(playbackLights.handle(PlexEvent.PLAY, new Playback(null, null, 100)))
                .thenReturn(PlexOutcome.applied("start-scene"));
        long before = playbackService.recent(1).stream().mapToLong(PlaybackEvent::id).max().orElse(0);
        mockMvc.perform(multipart("/plex").param("payload", PLAY)).andExpect(status().isOk());
        // The webhook answers at once; the event is recorded when the playback queue has run it.
        return await().atMost(Duration.ofSeconds(10))
                .until(() -> playbackService.recent(1).stream().filter(event -> event.id() > before).findFirst(),
                        Optional::isPresent)
                .orElseThrow();
    }
}
