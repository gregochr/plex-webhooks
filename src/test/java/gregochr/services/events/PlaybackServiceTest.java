package gregochr.services.events;

import gregochr.services.events.model.NowPlaying;
import gregochr.services.events.model.PlaybackEvent;
import gregochr.commands.execution.PlexCommand;
import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexMediaTypeConfig;
import gregochr.commands.PlexOutcome;
import gregochr.lights.Playback;
import gregochr.lights.PlaybackLights;
import gregochr.services.config.ConfigService;
import gregochr.services.plex.dto.PlexMetadataDto;
import gregochr.services.plex.dto.PlexPayloadDto;
import gregochr.services.plex.dto.PlexPlayerDto;
import gregochr.services.sse.SseService;
import gregochr.support.LogCapture;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.concurrent.CompletableFuture;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import static gregochr.support.TestClocks.FIXED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@DisplayName("Playback Service Tests")
public class PlaybackServiceTest {

    private final ArgumentCaptor<PlaybackEvent> eventCaptor = ArgumentCaptor.forClass(PlaybackEvent.class);
    private final ArgumentCaptor<NowPlaying> nowPlayingCaptor = ArgumentCaptor.forClass(NowPlaying.class);

    private PlaybackLights playbackLights;
    private SseService sseService;
    private ConfigService configService;
    private PlaybackHistory history;
    private PlaybackService service;

    /** FIXED is 2024-03-15T12:00:00Z: 1710504000000 ms, so ids start at that times 1000. */
    private static final long FIRST_ID = 1_710_504_000_000_000L;

    private static final String RAW = "{\"event\":\"media.play\",\"Account\":{\"title\":\"alice\"},"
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
                sseService, new PlexPayloadSanitizer(), history, FIXED, Optional.empty());
    }

    private static PlexPayloadDto episodePayload(String event) {
        return new PlexPayloadDto(event,
                new PlexMetadataDto("Cold Open", 2700000, "episode", "Slow Horses", 4, 2, 2025),
                new PlexPlayerDto("Living Room TV"));
    }

    private static PlexCommand episodeCommand(PlexEvent event) {
        return new PlexCommand(event, "Cold Open", 2700000, PlexMediaType.EPISODE);
    }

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

    @DisplayName("Concurrent events are recorded and broadcast in the same order, with unique ids")
    @Test
    public void concurrentEventsKeepOrder() throws Exception {
        int events = 64;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            List<Future<?>> futures = IntStream.range(0, events).<Future<?>>mapToObj(i -> executor.submit(() -> {
                start.await();
                service.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW, "plex");
                return null;
            })).toList();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        verify(sseService, times(events)).broadcast(eventCaptor.capture());
        List<Long> broadcastIds = eventCaptor.getAllValues().stream().map(PlaybackEvent::id).toList();
        List<Long> recordedOldestFirst = new ArrayList<>(service.recent(PlaybackHistory.CAPACITY).stream()
                .map(PlaybackEvent::id).toList());
        Collections.reverse(recordedOldestFirst);
        assertEquals(events, broadcastIds.size());
        assertEquals(recordedOldestFirst, broadcastIds);
        assertEquals(LongStream.range(FIRST_ID, FIRST_ID + events).boxed().toList(), broadcastIds);
        assertEquals(NowPlaying.State.PLAYING, service.nowPlaying().state());
    }

    private PlaybackService serviceWith(MutableClock clock, Optional<PlaybackHistoryWriter> writer) {
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.EPISODE, new PlexMediaTypeConfig(true, true, true, true, true));
        return new PlaybackService(playbackLights, configService, new PlexCommandConfig(configs), sseService,
                new PlexPayloadSanitizer(), history, clock, writer);
    }

    private long processedId(PlaybackService target) {
        return target.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW, "plex").id();
    }

    @DisplayName("When the clock moves on a millisecond the id jumps to that millisecond times 1000")
    @Test
    public void idFollowsClockForward() {
        MutableClock clock = new MutableClock();
        PlaybackService target = serviceWith(clock, Optional.empty());
        assertEquals(FIRST_ID, processedId(target));
        assertEquals(FIRST_ID + 1, processedId(target));

        clock.advance(Duration.ofMillis(1));

        assertEquals(FIRST_ID + 1000, processedId(target));
    }

    @DisplayName("When the clock goes back the ids keep increasing instead of repeating")
    @Test
    public void idsSurviveClockGoingBack() {
        MutableClock clock = new MutableClock();
        PlaybackService target = serviceWith(clock, Optional.empty());
        assertEquals(FIRST_ID, processedId(target));

        clock.advance(Duration.ofHours(-1));

        assertEquals(FIRST_ID + 1, processedId(target));
        assertEquals(FIRST_ID + 2, processedId(target));
    }

    @DisplayName("raiseNextId makes the next id at least the given value")
    @Test
    public void raiseNextIdRaises() {
        PlaybackService target = serviceWith(new MutableClock(), Optional.empty());

        target.raiseNextId(FIRST_ID + 5000);

        assertEquals(FIRST_ID + 5000, processedId(target));
    }

    @DisplayName("raiseNextId never lowers the next id")
    @Test
    public void raiseNextIdNeverLowers() {
        PlaybackService target = serviceWith(new MutableClock(), Optional.empty());
        assertEquals(FIRST_ID, processedId(target));

        target.raiseNextId(5);

        assertEquals(FIRST_ID + 1, processedId(target));
    }

    @DisplayName("A recorded media event is offered to the writer, after it has been broadcast")
    @Test
    public void mediaEventIsOfferedToWriter() {
        PlaybackHistoryWriter writer = mock(PlaybackHistoryWriter.class);
        PlaybackService target = serviceWith(new MutableClock(), Optional.of(writer));

        PlaybackEvent event = target.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW,
                "plex");

        InOrder order = Mockito.inOrder(sseService, writer);
        order.verify(sseService).broadcast(event);
        order.verify(writer).offer(event);
    }

    @DisplayName("A non-media event is not offered to the writer")
    @Test
    public void nonMediaEventIsNotOffered() {
        PlaybackHistoryWriter writer = mock(PlaybackHistoryWriter.class);
        PlaybackService target = serviceWith(new MutableClock(), Optional.of(writer));

        target.process(new PlexCommand("library.new", PlexMediaType.MOVIE),
                new PlexPayloadDto("library.new", new PlexMetadataDto("Heat", 1, "movie")),
                "{\"event\":\"library.new\"}", "plex");

        verify(writer, never()).offer(eventCaptor.capture());
    }

    private PlaybackService queuedService(List<Runnable> waiting, int capacity) {
        return queuedService(waiting, capacity, sseService);
    }

    private PlaybackService queuedService(List<Runnable> waiting, int capacity, SseService sse) {
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.EPISODE, new PlexMediaTypeConfig(true, true, true, true, true));
        return new PlaybackService(playbackLights, configService, new PlexCommandConfig(configs), sse,
                new PlexPayloadSanitizer(), history, FIXED, Optional.empty(), new EventQueue(waiting::add, capacity));
    }

    @DisplayName("Submitted events run on the queue in the order they arrived, and not before it runs them")
    @Test
    public void submitKeepsArrivalOrder() {
        List<Runnable> waiting = new ArrayList<>();
        PlaybackService queued = queuedService(waiting, 8);
        when(playbackLights.handle(PlexEvent.PAUSE, Playback.unknown())).thenReturn(PlexOutcome.applied("stop-scene"));
        when(playbackLights.handle(PlexEvent.RESUME, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("start-scene"));

        CompletableFuture<PlaybackEvent> pause = queued.submit(episodeCommand(PlexEvent.PAUSE),
                episodePayload("media.pause"), RAW, "plex");
        CompletableFuture<PlaybackEvent> resume = queued.submit(episodeCommand(PlexEvent.RESUME),
                episodePayload("media.resume"), RAW, "plex");

        assertFalse(pause.isDone());
        assertFalse(resume.isDone());
        verifyNoInteractions(playbackLights);

        waiting.forEach(Runnable::run);

        InOrder order = Mockito.inOrder(playbackLights);
        order.verify(playbackLights).handle(PlexEvent.PAUSE, Playback.unknown());
        order.verify(playbackLights).handle(PlexEvent.RESUME, Playback.unknown());
        assertEquals("stop-scene", pause.join().sceneId());
        assertEquals("start-scene", resume.join().sceneId());
        assertTrue(pause.join().id() < resume.join().id());
    }

    @DisplayName("A full queue does not run the event: it is recorded as FAILED and a warning names no one")
    @Test
    public void submitWhenTheQueueIsFull() {
        List<Runnable> waiting = new ArrayList<>();
        PlaybackService queued = queuedService(waiting, 1);
        queued.submit(episodeCommand(PlexEvent.PAUSE), episodePayload("media.pause"), RAW, "plex");

        try (LogCapture log = new LogCapture(PlaybackService.class)) {
            PlaybackEvent refused = queued.submit(episodeCommand(PlexEvent.RESUME), episodePayload("media.resume"),
                    RAW, "plex").join();

            assertEquals(PlexOutcome.Kind.FAILED, refused.outcome());
            assertEquals(1, log.warnings().size());
            assertTrue(log.warnings().get(0).contains("playback queue is full"));
            assertFalse(log.warnings().get(0).contains("Cold Open"));
            assertFalse(log.warnings().get(0).contains("alice"));
        }
        assertEquals(1, waiting.size());
        verifyNoInteractions(playbackLights);
    }

    @DisplayName("An event that cannot be recorded fails its future and is logged, and the next event still runs")
    @Test
    public void submitWhenRecordingFails() {
        List<Runnable> waiting = new ArrayList<>();
        AtomicInteger broadcasts = new AtomicInteger();
        SseService breaking = mock(SseService.class, invocation -> {
            if ("broadcast".equals(invocation.getMethod().getName()) && broadcasts.getAndIncrement() == 0) {
                throw new IllegalStateException("broadcast broke");
            }
            return null;
        });
        PlaybackService queued = queuedService(waiting, 8, breaking);
        CompletableFuture<PlaybackEvent> first = queued.submit(episodeCommand(PlexEvent.PAUSE),
                episodePayload("media.pause"), RAW, "plex");
        CompletableFuture<PlaybackEvent> second = queued.submit(episodeCommand(PlexEvent.RESUME),
                episodePayload("media.resume"), RAW, "plex");

        try (LogCapture log = new LogCapture(PlaybackService.class)) {
            waiting.forEach(Runnable::run);

            assertTrue(log.warnings().get(0).contains("broadcast broke"));
        }

        assertTrue(first.isCompletedExceptionally());
        assertEquals("media.resume", second.join().event());
    }

    @DisplayName("An Error while an event runs releases its waiter and is not swallowed")
    @Test
    public void submitReleasesTheWaiterOnAnError() {
        List<Runnable> waiting = new ArrayList<>();
        PlaybackService queued = queuedService(waiting, 8);
        when(playbackLights.handle(PlexEvent.PAUSE, Playback.unknown())).thenThrow(new AssertionError("broken"));
        CompletableFuture<PlaybackEvent> failing = queued.submit(episodeCommand(PlexEvent.PAUSE),
                episodePayload("media.pause"), RAW, "plex");

        AssertionError thrown = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
                () -> waiting.get(0).run());

        assertEquals("broken", thrown.getMessage());
        assertTrue(failing.isCompletedExceptionally());
    }

    @DisplayName("Events dropped when the queue is shut down release their waiters")
    @Test
    public void shutdownReleasesQueuedWaiters() throws InterruptedException {
        EventQueue real = new EventQueue();
        PlaybackService queued = new PlaybackService(playbackLights, configService,
                new PlexCommandConfig(new EnumMap<>(PlexMediaType.class)), sseService, new PlexPayloadSanitizer(),
                history, FIXED, Optional.empty(), real);
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch never = new CountDownLatch(1);
        real.offer(() -> {
            running.countDown();
            try {
                never.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(running.await(10, TimeUnit.SECONDS));
        CompletableFuture<PlaybackEvent> waiting = queued.submit(episodeCommand(PlexEvent.PAUSE),
                episodePayload("media.pause"), RAW, "plex");

        real.destroy();

        assertTrue(waiting.isCompletedExceptionally());
        org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.CancellationException.class,
                waiting::join);
    }

    @DisplayName("An event submitted after the queue was shut down is recorded as FAILED, not left waiting")
    @Test
    public void submitAfterShutdown() {
        EventQueue real = new EventQueue();
        real.destroy();
        PlaybackService queued = new PlaybackService(playbackLights, configService,
                new PlexCommandConfig(new EnumMap<>(PlexMediaType.class)), sseService, new PlexPayloadSanitizer(),
                history, FIXED, Optional.empty(), real);

        PlaybackEvent event = queued.submit(episodeCommand(PlexEvent.PAUSE), episodePayload("media.pause"), RAW,
                "plex").join();

        assertEquals(PlexOutcome.Kind.FAILED, event.outcome());
    }
}
