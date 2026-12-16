package gregochr.services.events;

import gregochr.support.LogCapture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Event Queue Tests")
public class EventQueueTest {

    /** An executor that keeps what it is given until the test runs it, so nothing depends on a thread's timing. */
    private final List<Runnable> waiting = new ArrayList<>();

    private void runAll() {
        List<Runnable> batch = new ArrayList<>(waiting);
        waiting.clear();
        batch.forEach(Runnable::run);
    }

    @DisplayName("Tasks run in the order they were offered, and not before the executor runs them")
    @Test
    public void runsInOrder() {
        EventQueue queue = new EventQueue(waiting::add, 3);
        List<String> ran = new ArrayList<>();

        assertTrue(queue.offer(() -> ran.add("pause")));
        assertTrue(queue.offer(() -> ran.add("resume")));
        assertEquals(List.of(), ran);

        runAll();

        assertEquals(List.of("pause", "resume"), ran);
    }

    @DisplayName("An offer beyond the capacity is refused, and the queue accepts again once a task has run")
    @Test
    public void refusesWhenFull() {
        EventQueue queue = new EventQueue(waiting::add, 2);
        List<String> ran = new ArrayList<>();

        assertTrue(queue.offer(() -> ran.add("a")));
        assertTrue(queue.offer(() -> ran.add("b")));
        assertFalse(queue.offer(() -> ran.add("c")));

        waiting.remove(0).run();

        assertTrue(queue.offer(() -> ran.add("d")));
        runAll();
        assertEquals(List.of("a", "b", "d"), ran);
    }

    @DisplayName("A task that throws still frees its place")
    @Test
    public void aFailingTaskFreesItsPlace() {
        EventQueue queue = new EventQueue(waiting::add, 1);
        assertTrue(queue.offer(() -> {
            throw new IllegalStateException("boom");
        }));

        IllegalStateException thrown = assertThrows(IllegalStateException.class, this::runAll);

        assertEquals("boom", thrown.getMessage());

        assertTrue(queue.offer(() -> { }));
    }

    @DisplayName("The inline queue runs a task at once")
    @Test
    public void inlineRunsAtOnce() {
        List<String> ran = new ArrayList<>();

        assertTrue(EventQueue.inline().offer(() -> ran.add("now")));

        assertEquals(List.of("now"), ran);
    }

    @DisplayName("The application's queue runs tasks one at a time, in order, on a single worker thread")
    @Test
    public void realQueueKeepsOrderOnOneThread() throws InterruptedException {
        EventQueue queue = new EventQueue();
        List<String> ran = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch done = new CountDownLatch(3);
        for (String name : List.of("one", "two", "three")) {
            assertTrue(queue.offer(() -> {
                ran.add(name + "@" + Thread.currentThread().getName());
                done.countDown();
            }));
        }

        assertTrue(done.await(10, TimeUnit.SECONDS));
        queue.destroy();

        assertEquals(List.of("one@plex-events", "two@plex-events", "three@plex-events"), ran);
    }

    @DisplayName("Closing a queue that runs on the caller's executor leaves that executor alone")
    @Test
    public void destroyOfAnInjectedExecutorIsHarmless() {
        EventQueue queue = new EventQueue(waiting::add, 1);

        queue.destroy();

        assertTrue(queue.offer(() -> { }));
    }

    @DisplayName("An executor that refuses the task leaves no place taken, and the offer is refused")
    @Test
    public void rejectedExecutionFreesItsPlace() {
        boolean[] refuse = {true};
        EventQueue queue = new EventQueue(task -> {
            if (refuse[0]) {
                throw new RejectedExecutionException("shut down");
            }
            waiting.add(task);
        }, 1);

        assertFalse(queue.offer(() -> { }));
        refuse[0] = false;

        assertTrue(queue.offer(() -> { }));
    }

    @DisplayName("After the application's queue is destroyed an offer is refused, not thrown")
    @Test
    public void offerAfterDestroy() {
        EventQueue queue = new EventQueue();
        queue.destroy();

        assertFalse(queue.offer(() -> { }));
        assertFalse(queue.offer(() -> { }));
    }

    @DisplayName("Destroying the queue tells the owner of every event it dropped unrun, and warns with the count")
    @Test
    public void destroyReportsDroppedEvents() throws InterruptedException {
        EventQueue queue = new EventQueue();
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch never = new CountDownLatch(1);
        List<String> dropped = java.util.Collections.synchronizedList(new ArrayList<>());
        assertTrue(queue.offer(() -> {
            running.countDown();
            try {
                never.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, () -> dropped.add("running")));
        assertTrue(running.await(10, TimeUnit.SECONDS));
        assertTrue(queue.offer(() -> { }, () -> dropped.add("second")));
        assertTrue(queue.offer(() -> { }, () -> dropped.add("third")));

        try (LogCapture log = new LogCapture(EventQueue.class)) {
            queue.destroy();

            assertEquals(List.of("second", "third"), dropped);
            assertEquals(1, log.warnings().size());
            assertTrue(log.warnings().get(0).contains("2 events"));
        }
    }

    @DisplayName("Destroying an idle queue says nothing")
    @Test
    public void destroyWhenIdle() {
        EventQueue queue = new EventQueue();

        try (LogCapture log = new LogCapture(EventQueue.class)) {
            queue.destroy();

            assertEquals(0, log.warnings().size());
        }
    }

    @DisplayName("The application's worker thread is a daemon, so it never keeps the JVM alive")
    @Test
    public void workerThreadIsADaemon() throws InterruptedException {
        EventQueue queue = new EventQueue();
        List<Boolean> daemon = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch done = new CountDownLatch(1);
        assertTrue(queue.offer(() -> {
            daemon.add(Thread.currentThread().isDaemon());
            done.countDown();
        }));

        assertTrue(done.await(10, TimeUnit.SECONDS));
        queue.destroy();

        assertEquals(List.of(true), daemon);
    }
}
