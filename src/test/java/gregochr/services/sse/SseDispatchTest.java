package gregochr.services.sse;

import gregochr.support.TaskSchedulers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.LongFunction;

import static gregochr.support.TestClocks.FIXED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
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

    /** A dispatcher the test runs by hand: tasks wait in the queue until {@link #runAll()}. */
    private static final class HeldDispatcher extends AbstractExecutorService {
        private final Queue<Runnable> queue = new ArrayDeque<>();

        @Override
        public void execute(Runnable task) {
            queue.add(task);
        }

        @Override
        public void shutdown() {
            // nothing to stop: tasks run only when the test says so
        }

        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }

        void runAll() {
            Runnable task;
            while ((task = queue.poll()) != null) {
                task.run();
            }
        }
    }

    /** Fails its next send after running an action, such as the same client reconnecting mid-send. */
    private static final class FailingEmitter extends SseEmitter {
        private Runnable beforeFailing = () -> { };
        private boolean failing;

        FailingEmitter() {
            super(1000L);
        }

        void failNextSendAfter(Runnable action) {
            beforeFailing = action;
            failing = true;
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (failing) {
                beforeFailing.run();
                throw new IOException("write failed");
            }
        }
    }

    /**
     * Counts every send attempt and records what is sent. Once completed, as a replaced stream's emitter is, a send
     * throws IllegalStateException as the container's does; it can also be told to throw that on every send.
     */
    private static final class ClosableEmitter extends SseEmitter {
        final List<String> sent = new ArrayList<>();
        int attempts;
        private boolean completed;
        boolean failing;

        ClosableEmitter() {
            super(1000L);
        }

        @Override
        public void send(SseEventBuilder builder) {
            attempts++;
            if (completed || failing) {
                throw new IllegalStateException("ResponseBodyEmitter has already completed");
            }
            StringBuilder wire = new StringBuilder();
            for (DataWithMediaType part : builder.build()) {
                wire.append(part.getData());
            }
            sent.add(wire.toString());
        }

        @Override
        public synchronized void complete() {
            completed = true;
        }
    }

    private static final String CONFIG_1 = "event:config\ndata: {\"v\":1}\n\n";
    private static final String HEARTBEAT = "event:heartbeat\ndata: {}\n\n";

    @DisplayName("A client that reconnects while a broadcast is queued is skipped for the old stream, and the others"
            + " still receive it")
    @Test
    public void reconnectedClientIsSkippedAndTheOthersStillReceive() {
        ClosableEmitter a = new ClosableEmitter();
        ClosableEmitter oldB = new ClosableEmitter();
        ClosableEmitter c = new ClosableEmitter();
        ClosableEmitter newB = new ClosableEmitter();
        Iterator<SseEmitter> emitters = List.<SseEmitter>of(a, oldB, c, newB).iterator();
        HeldDispatcher dispatcher = new HeldDispatcher();
        SseService service = serviceWith(dispatcher, timeout -> emitters.next());
        service.subscribe("a", "agent", "10.0.0.1");
        service.subscribe("b", "agent", "10.0.0.2");
        service.subscribe("c", "agent", "10.0.0.3");

        service.broadcastConfig(Map.of("v", 1));
        service.subscribe("b", "agent", "10.0.0.2");
        dispatcher.runAll();

        assertEquals(List.of("event:connected\ndata: {}\n\n", CONFIG_1), a.sent);
        assertEquals(List.of("event:connected\ndata: {}\n\n", CONFIG_1), c.sent);
        assertEquals(1, oldB.attempts);
        assertEquals(List.of("event:connected\ndata: {}\n\n"), newB.sent);
        assertEquals(3, service.getClientCount());
        assertSame(newB, service.getClient("b").emitter());
    }

    @DisplayName("A client removed while a broadcast is queued is skipped, and the others still receive it")
    @Test
    public void removedClientIsSkippedAndTheOthersStillReceive() {
        ClosableEmitter a = new ClosableEmitter();
        ClosableEmitter b = new ClosableEmitter();
        Iterator<SseEmitter> emitters = List.<SseEmitter>of(a, b).iterator();
        HeldDispatcher dispatcher = new HeldDispatcher();
        SseService service = serviceWith(dispatcher, timeout -> emitters.next());
        service.subscribe("a", "agent", "10.0.0.1");
        service.subscribe("b", "agent", "10.0.0.2");

        service.broadcastConfig(Map.of("v", 1));
        service.removeIfSameEmitter("a", a, "test");
        dispatcher.runAll();

        assertEquals(1, a.attempts);
        assertEquals(List.of("event:connected\ndata: {}\n\n", CONFIG_1), b.sent);
    }

    @DisplayName("A recipient whose send throws IllegalStateException is removed and the later recipients still"
            + " receive the broadcast")
    @Test
    public void illegalStateOnBroadcastDoesNotStopLaterRecipients() {
        ClosableEmitter a = new ClosableEmitter();
        ClosableEmitter b = new ClosableEmitter();
        ClosableEmitter c = new ClosableEmitter();
        Iterator<SseEmitter> emitters = List.<SseEmitter>of(a, b, c).iterator();
        HeldDispatcher dispatcher = new HeldDispatcher();
        SseService service = serviceWith(dispatcher, timeout -> emitters.next());
        service.subscribe("a", "agent", "10.0.0.1");
        service.subscribe("b", "agent", "10.0.0.2");
        service.subscribe("c", "agent", "10.0.0.3");
        a.failing = true;

        service.broadcastConfig(Map.of("v", 1));
        dispatcher.runAll();

        assertEquals(List.of("event:connected\ndata: {}\n\n", CONFIG_1), b.sent);
        assertEquals(List.of("event:connected\ndata: {}\n\n", CONFIG_1), c.sent);
        assertEquals(2, service.getClientCount());
        assertNull(service.getClient("a"));
    }

    @DisplayName("A client whose heartbeat throws IllegalStateException is removed and the later clients still"
            + " receive it")
    @Test
    public void illegalStateOnHeartbeatDoesNotStopLaterClients() {
        ClosableEmitter a = new ClosableEmitter();
        ClosableEmitter b = new ClosableEmitter();
        ClosableEmitter c = new ClosableEmitter();
        Iterator<SseEmitter> emitters = List.<SseEmitter>of(a, b, c).iterator();
        SseService service = serviceWith(new HeldDispatcher(), timeout -> emitters.next());
        service.subscribe("a", "agent", "10.0.0.1");
        service.subscribe("b", "agent", "10.0.0.2");
        service.subscribe("c", "agent", "10.0.0.3");
        a.failing = true;

        service.heartbeat();

        assertEquals(List.of("event:connected\ndata: {}\n\n", HEARTBEAT), b.sent);
        assertEquals(List.of("event:connected\ndata: {}\n\n", HEARTBEAT), c.sent);
        assertEquals(2, service.getClientCount());
        assertNull(service.getClient("a"));
    }

    private static SseService serviceWith(ExecutorService dispatcher, LongFunction<SseEmitter> factory) {
        return new SseService(30000, TaskSchedulers.returning(TaskSchedulers.future(), TaskSchedulers.future()),
                FIXED, factory, dispatcher);
    }

    @DisplayName("A client that connects while a broadcast is queued does not receive it")
    @Test
    public void lateClientDoesNotReceiveEarlierBroadcast() {
        RecordingSseEmitter existing = new RecordingSseEmitter(1000L);
        RecordingSseEmitter late = new RecordingSseEmitter(1000L);
        Iterator<RecordingSseEmitter> emitters = List.of(existing, late).iterator();
        HeldDispatcher dispatcher = new HeldDispatcher();
        SseService service = serviceWith(dispatcher, timeout -> emitters.next());
        service.subscribe("existing", "agent", "10.0.0.1");

        service.broadcastConfig(Map.of("v", 1));
        service.subscribe("late", "agent", "10.0.0.2");
        dispatcher.runAll();

        assertEquals(List.of("event:connected\ndata: {}\n\n", "event:config\ndata: {\"v\":1}\n\n"),
                existing.sent());
        assertEquals(List.of("event:connected\ndata: {}\n\n"), late.sent());
    }

    @DisplayName("A failed send for an old stream does not remove the client that reconnected under the same id")
    @Test
    public void failedOldBroadcastSendKeepsTheReconnectedClient() {
        FailingEmitter old = new FailingEmitter();
        RecordingSseEmitter replacement = new RecordingSseEmitter(1000L);
        Iterator<SseEmitter> emitters = List.<SseEmitter>of(old, replacement).iterator();
        HeldDispatcher dispatcher = new HeldDispatcher();
        SseService service = serviceWith(dispatcher, timeout -> emitters.next());
        service.subscribe("client-1", "agent", "10.0.0.1");

        service.broadcastConfig(Map.of("v", 1));
        old.failNextSendAfter(() -> service.subscribe("client-1", "agent", "10.0.0.1"));
        dispatcher.runAll();
        service.broadcastConfig(Map.of("v", 2));
        dispatcher.runAll();

        assertEquals(1, service.getClientCount());
        assertEquals(List.of("event:connected\ndata: {}\n\n", "event:config\ndata: {\"v\":2}\n\n"),
                replacement.sent());
    }

    @DisplayName("A failed heartbeat for an old stream does not remove the client that reconnected under the same id")
    @Test
    public void failedOldHeartbeatKeepsTheReconnectedClient() {
        FailingEmitter old = new FailingEmitter();
        RecordingSseEmitter replacement = new RecordingSseEmitter(1000L);
        Iterator<SseEmitter> emitters = List.<SseEmitter>of(old, replacement).iterator();
        SseService service = serviceWith(new HeldDispatcher(), timeout -> emitters.next());
        service.subscribe("client-1", "agent", "10.0.0.1");

        old.failNextSendAfter(() -> service.subscribe("client-1", "agent", "10.0.0.1"));
        service.heartbeat();
        service.heartbeat();

        assertEquals(1, service.getClientCount());
        assertEquals(List.of("event:connected\ndata: {}\n\n", "event:heartbeat\ndata: {}\n\n"),
                replacement.sent());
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
