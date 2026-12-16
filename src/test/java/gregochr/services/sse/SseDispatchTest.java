package gregochr.services.sse;

import gregochr.support.TaskSchedulers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static gregochr.support.TestClocks.FIXED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Broadcast events are queued in call order and sent by one dispatcher, so they reach every client in the order they
 * were broadcast, and a slow client holds up the dispatcher and not the caller.
 */
@DisplayName("SSE broadcast dispatch")
public class SseDispatchTest {

    private static final long WAIT_SECONDS = 10;

    /** The first send blocks until released, as a slow client's would; sends are recorded in the order they happen. */
    private static final class SlowFirstSend extends SseEmitter {
        final List<String> sent = new CopyOnWriteArrayList<>();
        final CountDownLatch firstSendStarted = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        private boolean first = true;

        SlowFirstSend(Long timeout) {
            super(timeout);
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            StringBuilder wire = new StringBuilder();
            for (DataWithMediaType part : builder.build()) {
                wire.append(part.getData());
            }
            String text = wire.toString();
            if (first && text.startsWith("event:config")) {
                first = false;
                firstSendStarted.countDown();
                try {
                    if (!release.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                        throw new IOException("never released");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException(e);
                }
            }
            sent.add(text);
        }
    }

    @DisplayName("A slow client does not hold up the caller, and events leave in the order they were broadcast")
    @Test
    public void slowClientDoesNotBlockTheCallerAndOrderIsKept() throws Exception {
        SlowFirstSend emitter = new SlowFirstSend(1000L);
        ExecutorService dispatcher = SseService.newDispatcher();
        SseService service = new SseService(30000, TaskSchedulers.returning(TaskSchedulers.future(),
                TaskSchedulers.future()), FIXED, timeout -> emitter, dispatcher);
        service.subscribe("client-1", "agent", "10.0.0.1");

        service.broadcastConfig(Map.of("v", 1));
        assertTrue(emitter.firstSendStarted.await(WAIT_SECONDS, TimeUnit.SECONDS));
        service.broadcastConfig(Map.of("v", 2));
        service.broadcastConfig(Map.of("v", 3));
        assertEquals(1, emitter.sent.size());

        emitter.release.countDown();
        dispatcher.shutdown();
        assertTrue(dispatcher.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));

        assertEquals(List.of("event:connected\ndata: {}\n\n"), emitter.sent.subList(0, 1));
        assertEquals(List.of(
                "event:config\ndata: {\"v\":1}\n\n",
                "event:config\ndata: {\"v\":2}\n\n",
                "event:config\ndata: {\"v\":3}\n\n"), emitter.sent.subList(1, 4));
    }

    @DisplayName("Destroying the service stops its own dispatcher")
    @Test
    public void destroyStopsTheDispatcher() {
        ExecutorService dispatcher = Executors.newSingleThreadExecutor();
        SseService service = new SseService(30000, TaskSchedulers.returning(TaskSchedulers.future(),
                TaskSchedulers.future()), FIXED, SseEmitter::new, dispatcher);

        service.destroy();

        assertTrue(dispatcher.isShutdown());
    }

    @DisplayName("The dispatcher is one named daemon thread, so queued events leave in order and never keep the JVM up")
    @Test
    public void dispatcherIsOneNamedDaemonThread() throws Exception {
        ExecutorService dispatcher = SseService.newDispatcher();
        try {
            Thread first = dispatcher.submit(Thread::currentThread).get(WAIT_SECONDS, TimeUnit.SECONDS);
            Thread second = dispatcher.submit(Thread::currentThread).get(WAIT_SECONDS, TimeUnit.SECONDS);

            assertTrue(first.isDaemon());
            assertEquals("sse-dispatcher", first.getName());
            assertEquals(first, second);
        } finally {
            dispatcher.shutdownNow();
        }
    }
}
