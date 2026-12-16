package gregochr.services.events;

import gregochr.services.events.model.NowPlaying;
import gregochr.services.events.model.PlaybackEvent;
import gregochr.commands.execution.PlexCommand;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexOutcome;
import gregochr.lights.Playback;
import gregochr.services.plex.dto.PlexMetadataDto;
import gregochr.services.plex.dto.PlexPayloadDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Playback Service Tests")
public class PlaybackServiceTest extends PlaybackServiceTestBase {

    @DisplayName("A scene that is applied is recorded with every field, its scene id and the sanitised payload")
    @Test
    public void recordsAppliedScene() {
        when(playbackLights.handle(PlexEvent.PLAY, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("start-scene"));

        PlaybackEvent event = service.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW,
                "plex");

        assertEquals(new PlaybackEvent(FIRST_ID, "2024-03-15T12:00:00Z", "media.play", "episode", "Cold Open",
                "Slow Horses", 4, 2, 2025, "Living Room TV", PlexOutcome.Kind.SCENE_APPLIED, "start-scene", "plex",
                "{\"event\":\"media.play\",\"Player\":{\"title\":\"Living Room TV\"},"
                        + "\"Metadata\":{\"type\":\"episode\",\"title\":\"Cold Open\","
                        + "\"grandparentTitle\":\"Slow Horses\",\"parentIndex\":4,\"index\":2,\"year\":2025}}"), event);
    }

    @DisplayName("The event is broadcast after the command ran, then the now-playing state, and both are stored")
    @Test
    public void executesThenRecordsThenBroadcasts() {
        when(playbackLights.handle(PlexEvent.PLAY, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("start-scene"));

        PlaybackEvent event = service.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW,
                "plex");

        InOrder order = Mockito.inOrder(playbackLights, sseService);
        order.verify(playbackLights).handle(PlexEvent.PLAY, Playback.unknown());
        order.verify(sseService).broadcast(event);
        ArgumentCaptor<NowPlaying> now = ArgumentCaptor.forClass(NowPlaying.class);
        order.verify(sseService).broadcastNowPlaying(now.capture());
        assertEquals(NowPlaying.State.PLAYING, now.getValue().state());
        assertEquals("start-scene", now.getValue().sceneId());
        assertEquals(now.getValue(), service.nowPlaying());
        assertEquals(List.of(event), service.recent(10));
    }

    @DisplayName("The broadcast event carries the sanitised payload, never the raw one")
    @Test
    public void broadcastPayloadIsSanitised() {
        PlaybackEvent event = service.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW,
                "plex");

        assertFalse(event.payload().contains("Account"));
        assertFalse(event.payload().contains("203.0.113.42"));
        assertFalse(event.payload().contains("thumb"));
    }

    @DisplayName("Ids start at the clock's milliseconds times 1000 and count up, each event getting its own")
    @Test
    public void idsAreMonotonic() {
        PlaybackEvent first = service.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW,
                "plex");
        PlaybackEvent second = service.process(episodeCommand(PlexEvent.STOP), episodePayload("media.stop"), RAW,
                "plex");

        assertEquals(FIRST_ID, first.id());
        assertEquals(FIRST_ID + 1, second.id());
    }

    @DisplayName("The timestamp is the injected clock's instant as an ISO string")
    @Test
    public void timestampComesFromClock() {
        assertEquals("2024-03-15T12:00:00Z",
                service.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW, "plex").timestamp());
    }

    @DisplayName("The source is recorded as given")
    @Test
    public void sourceIsRecorded() {
        assertEquals("debug",
                service.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW, "debug").source());
    }

    @DisplayName("A failed scene change is recorded as FAILED with no scene id")
    @Test
    public void failedOutcome() {
        when(playbackLights.handle(PlexEvent.PLAY, Playback.unknown()))
                .thenReturn(PlexOutcome.of(PlexOutcome.Kind.FAILED));

        PlaybackEvent event = service.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW,
                "plex");

        assertEquals(PlexOutcome.Kind.FAILED, event.outcome());
        assertNull(event.sceneId());
    }

    @DisplayName("A RuntimeException from the Hue path is recorded as FAILED and is not rethrown")
    @Test
    public void hueExceptionIsRecordedAsFailed() {
        when(playbackLights.handle(PlexEvent.PLAY, Playback.unknown()))
                .thenThrow(new IllegalStateException("bridge exploded"));

        PlaybackEvent event = service.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW,
                "plex");

        assertEquals(PlexOutcome.Kind.FAILED, event.outcome());
        verify(sseService).broadcast(event);
        assertEquals(List.of(event), service.recent(10));
    }

    @DisplayName("With Hue integration off the event is recorded as IGNORED_HUE_DISABLED and the lights are untouched")
    @Test
    public void hueDisabled() {
        configService.setHueIntegrationEnabled(false);

        PlaybackEvent event = service.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW,
                "plex");

        assertEquals(PlexOutcome.Kind.IGNORED_HUE_DISABLED, event.outcome());
        verify(playbackLights, never()).handle(PlexEvent.PLAY, Playback.unknown());
    }

    @DisplayName("A disabled rule is recorded as IGNORED_RULE_OFF")
    @Test
    public void ruleOff() {
        PlexCommand command = new PlexCommand(PlexEvent.SCROBBLE, "Heat", 1, PlexMediaType.MOVIE);

        PlaybackEvent event = service.process(command,
                new PlexPayloadDto("media.scrobble", new PlexMetadataDto("Heat", 1, "movie")), RAW, "plex");

        assertEquals(PlexOutcome.Kind.IGNORED_RULE_OFF, event.outcome());
    }

    @DisplayName("A recognised event for an unsupported media type is recorded as IGNORED_UNSUPPORTED")
    @Test
    public void unsupportedMediaType() {
        PlexCommand command = new PlexCommand("media.play", null);

        PlaybackEvent event = service.process(command,
                new PlexPayloadDto("media.play", new PlexMetadataDto("Gig", 1, "show")), RAW, "plex");

        assertEquals(PlexOutcome.Kind.IGNORED_UNSUPPORTED, event.outcome());
        assertEquals("show", event.mediaType());
        assertEquals(NowPlaying.State.IDLE, service.nowPlaying().state());
    }

    @DisplayName("A recognised event with an unknown media type is recorded as IGNORED_UNKNOWN_TYPE")
    @Test
    public void unknownMediaType() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "x", 0, null);

        PlaybackEvent event = service.process(command,
                new PlexPayloadDto("media.play", new PlexMetadataDto("x", 0, "bogus")), RAW, "debug");

        assertEquals(PlexOutcome.Kind.IGNORED_UNKNOWN_TYPE, event.outcome());
        assertEquals("bogus", event.mediaType());
        assertEquals(NowPlaying.State.IDLE, service.nowPlaying().state());
    }

    @DisplayName("A payload with no Metadata or Player gives an event with those fields empty")
    @Test
    public void payloadWithoutMetadataOrPlayer() {
        PlaybackEvent event = service.process(new PlexCommand("media.play", null),
                new PlexPayloadDto("media.play", null), "{\"event\":\"media.play\"}", "plex");

        assertNull(event.mediaType());
        assertNull(event.title());
        assertNull(event.player());
        assertNull(event.year());
        assertEquals("{\"event\":\"media.play\"}", event.payload());
    }

    @DisplayName("A media event is stored in the history and updates now-playing")
    @Test
    public void mediaEventStored() {
        service.process(episodeCommand(PlexEvent.PAUSE), episodePayload("media.pause"), RAW, "plex");

        assertEquals(1, service.recent(10).size());
        assertEquals(NowPlaying.State.PAUSED, service.nowPlaying().state());
    }

    @DisplayName("A non-media event is broadcast but is not stored and does not touch now-playing")
    @Test
    public void nonMediaEventNotStored() {
        PlaybackEvent event = service.process(new PlexCommand("library.new", PlexMediaType.MOVIE),
                new PlexPayloadDto("library.new", new PlexMetadataDto("Heat", 1, "movie")),
                "{\"event\":\"library.new\"}", "plex");

        verify(sseService).broadcast(event);
        verify(sseService, never()).broadcastNowPlaying(nowPlayingCaptor.capture());
        assertEquals(List.of(), service.recent(10));
        assertEquals(NowPlaying.State.IDLE, service.nowPlaying().state());
    }

    @DisplayName("An event with no name is treated as non-media")
    @Test
    public void nullEventNotStored() {
        service.process(new PlexCommand((String) null, null), new PlexPayloadDto(null, null), "{}", "plex");

        assertEquals(List.of(), service.recent(10));
    }

    @DisplayName("A media event the app does not recognise is stored, with the outcome IGNORED_UNSUPPORTED")
    @Test
    public void unrecognisedMediaEventStored() {
        service.process(new PlexCommand("media.rate", PlexMediaType.MOVIE),
                new PlexPayloadDto("media.rate", new PlexMetadataDto("Heat", 1, "movie")),
                "{\"event\":\"media.rate\"}", "plex");

        assertEquals(PlexOutcome.Kind.IGNORED_UNSUPPORTED, service.recent(10).get(0).outcome());
        verify(sseService).broadcastNowPlaying(service.nowPlaying());
    }
}
