package gregochr.services.events;

import gregochr.services.events.model.NowPlaying;
import gregochr.services.events.model.PlaybackEvent;
import gregochr.commands.PlexEvent;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@DisplayName("Playback Service ids and ordering")
public class PlaybackServiceIdsTest extends PlaybackServiceTestBase {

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
}
