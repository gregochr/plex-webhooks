package gregochr.services.events;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executor;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A bounded FIFO queue with one worker thread: the Plex events run in the order they arrived, one at a time, off the
 * webhook's thread. A pause then a resume can never be applied as a resume then a pause, and a slow hue-service never
 * holds the webhook open.
 *
 * <p>When {@value #CAPACITY} events are already waiting, {@link #offer} refuses the next one.
 */
@Component
public class EventQueue implements DisposableBean {
    /** How many events may wait (the one being run included). */
    public static final int CAPACITY = 64;

    private static final Logger LOGGER = LogManager.getLogger(EventQueue.class);

    /** A queued task with what to do if it is dropped unrun at shutdown. */
    private record Queued(Runnable task, Runnable onDropped, AtomicInteger pending) implements Runnable {
        @Override
        public void run() {
            try {
                task.run();
            } finally {
                pending.decrementAndGet();
            }
        }
    }

    private final Executor executor;
    private final ExecutorService owned;
    private final int capacity;
    private final AtomicInteger pending = new AtomicInteger();

    /** The queue the application runs: one daemon worker thread. */
    public EventQueue() {
        this(Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "plex-events");
            thread.setDaemon(true);
            return thread;
        }), CAPACITY, true);
    }

    /**
     * A queue over an executor the caller controls; it must run tasks one at a time, in submission order.
     *
     * @param executor the executor
     * @param capacity how many events may wait
     */
    EventQueue(Executor executor, int capacity) {
        this(executor, capacity, false);
    }

    private EventQueue(Executor executor, int capacity, boolean owns) {
        this.executor = executor;
        this.owned = owns ? (ExecutorService) executor : null;
        this.capacity = capacity;
    }

    /** A queue that runs each event at once on the caller's thread, for code that needs the answer. */
    static EventQueue inline() {
        return new EventQueue(Runnable::run, Integer.MAX_VALUE);
    }

    /**
     * Queues a task.
     *
     * @param task the task; it must not throw
     * @return false when the queue is full and the task was not queued
     */
    public boolean offer(Runnable task) {
        return offer(task, () -> { });
    }

    /**
     * Queues a task.
     *
     * @param task      the task; it must not throw
     * @param onDropped run if the queue is shut down before the task has run, so whoever waits for it can be told
     * @return false when the queue is full or shut down and the task was not queued
     */
    public boolean offer(Runnable task, Runnable onDropped) {
        if (pending.incrementAndGet() > capacity) {
            pending.decrementAndGet();
            return false;
        }
        try {
            executor.execute(new Queued(task, onDropped, pending));
        } catch (RejectedExecutionException e) {
            pending.decrementAndGet();
            return false;
        }
        return true;
    }

    @Override
    public void destroy() {
        if (owned != null) {
            List<Runnable> dropped = owned.shutdownNow();
            dropped.forEach(runnable -> {
                if (runnable instanceof Queued queued) {
                    queued.onDropped().run();
                }
            });
            if (!dropped.isEmpty()) {
                LOGGER.warn("[ The playback queue was shut down with {} events not yet run ]", dropped.size());
            }
        }
    }
}
