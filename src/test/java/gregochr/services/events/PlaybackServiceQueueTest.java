package gregochr.services.events;

import gregochr.support.DaylightGates;
import gregochr.services.events.model.PlaybackEvent;
import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexMediaTypeConfig;
import gregochr.commands.PlexOutcome;
import gregochr.lights.Playback;
import gregochr.services.sse.SseService;
import gregochr.support.LogCapture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.concurrent.CompletableFuture;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static gregochr.support.TestClocks.FIXED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@DisplayName("Playback Service queue")
public class PlaybackServiceQueueTest extends PlaybackServiceTestBase {

    private PlaybackService queuedService(List<Runnable> waiting, int capacity) {
        return queuedService(waiting, capacity, sseService);
    }

    private PlaybackService queuedService(List<Runnable> waiting, int capacity, SseService sse) {
        Map<PlexMediaType, PlexMediaTypeConfig> configs = new EnumMap<>(PlexMediaType.class);
        configs.put(PlexMediaType.EPISODE, new PlexMediaTypeConfig(true, true, true, true, true));
        return new PlaybackService(playbackLights, configService, new PlexCommandConfig(configs),
                DaylightGates.off(), sse,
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
                new PlexCommandConfig(new EnumMap<>(PlexMediaType.class)),
                DaylightGates.off(), sseService, new PlexPayloadSanitizer(),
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
                new PlexCommandConfig(new EnumMap<>(PlexMediaType.class)),
                DaylightGates.off(), sseService, new PlexPayloadSanitizer(),
                history, FIXED, Optional.empty(), real);

        PlaybackEvent event = queued.submit(episodeCommand(PlexEvent.PAUSE), episodePayload("media.pause"), RAW,
                "plex").join();

        assertEquals(PlexOutcome.Kind.FAILED, event.outcome());
    }
}
