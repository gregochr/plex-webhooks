package gregochr.services.config;

import gregochr.controllers.ConfigController;
import gregochr.controllers.ConfigController.DaylightRequest;
import gregochr.lights.DaylightRules;
import gregochr.services.config.view.ClientConfig;
import gregochr.services.config.view.ClientConfigService;
import gregochr.services.config.view.ConfigurationViewService;
import gregochr.services.sse.SseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Two config changes made at the same moment must reach dashboards in the order they were made, each carrying the
 * configuration its own change produced: a dashboard keeps the newest and drops what an event has overtaken, so a
 * stale event arriving last would be the one it keeps. Gated with latches, no sleeps.
 */
@DisplayName("Config change broadcast order")
public class ConfigBroadcastOrderTest {

    private static final long WAIT_SECONDS = 10;

    private final AtomicReference<String> written = new AtomicReference<>("none");
    private final AtomicInteger snapshots = new AtomicInteger();
    private final CountDownLatch firstSnapshotTaken = new CountDownLatch(1);
    private final CountDownLatch releaseFirstSnapshot = new CountDownLatch(1);
    private SseService sseService;
    private final Map<String, ResponseEntity<Object>> answers = new ConcurrentHashMap<>();
    private ConfigurationViewService viewService;
    private ClientConfigService clientConfigService;
    private ConfigController controller;

    private static DaylightRequest request(String latitude) {
        return new DaylightRequest(true, latitude, "20", "", "UTC");
    }

    private static ClientConfig configWith(String latitude) {
        return new ClientConfig(true, new ClientConfig.Scenes("", ""), Map.of(),
                new ClientConfig.Daylight(true, latitude, "20", "", "UTC", "on", null, null));
    }

    @BeforeEach
    public void setUp() throws IOException {
        viewService = mock(ConfigurationViewService.class);
        for (String latitude : List.of("10", "11")) {
            doAnswer(invocation -> {
                written.set(latitude);
                return null;
            }).when(viewService).saveProperties(eq(DaylightRules.checkedUpdates(true, latitude, "20", "", "UTC")));
        }
        clientConfigService = mock(ClientConfigService.class);
        when(clientConfigService.snapshot()).thenAnswer(invocation -> {
            ClientConfig snapshot = configWith(written.get());
            if (snapshots.incrementAndGet() == 1) {
                // The first change has been written and its snapshot taken; hold it here until released.
                firstSnapshotTaken.countDown();
                releaseFirstSnapshot.await(WAIT_SECONDS, TimeUnit.SECONDS);
            }
            return snapshot;
        });
        sseService = mock(SseService.class);
        controller = new ConfigController(new ConfigService(), sseService, viewService, clientConfigService);
    }

    @DisplayName("Two concurrent saves broadcast in write order, each with the snapshot of its own write")
    @Test
    public void concurrentSavesBroadcastInWriteOrder() throws Exception {
        Thread first = new Thread(() -> save("10"));
        Thread second = new Thread(() -> save("11"));
        first.start();
        assertTrue(firstSnapshotTaken.await(WAIT_SECONDS, TimeUnit.SECONDS));

        second.start();
        // The second save either gets through completely (nothing orders it) or is held waiting for the first.
        while (second.isAlive() && second.getState() != Thread.State.BLOCKED) {
            Thread.onSpinWait();
        }
        releaseFirstSnapshot.countDown();
        first.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
        second.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
        assertFalse(first.isAlive());
        assertFalse(second.isAlive());

        ArgumentCaptor<ClientConfig> broadcast = ArgumentCaptor.forClass(ClientConfig.class);
        verify(sseService, times(2)).broadcastConfig(broadcast.capture());
        List<ClientConfig> events = broadcast.getAllValues();
        assertEquals(List.of(configWith("10"), configWith("11")),
                events.stream().map(event -> event.withRevision(null)).toList());
        // Each snapshot has its own revision, in the order of the writes, and each save is answered with its own.
        assertEquals(events.get(0).revision().bootId(), events.get(1).revision().bootId());
        assertTrue(events.get(0).revision().seq() < events.get(1).revision().seq());
        assertEquals(events.get(0), answers.get("10").getBody());
        assertEquals(events.get(1), answers.get("11").getBody());
    }

    @DisplayName("Every configuration handed out carries the boot id and a revision that rises with each one: "
            + "GET, a save's answer and its event")
    @Test
    public void revisionRisesWithEverySnapshot() throws Exception {
        releaseFirstSnapshot.countDown();
        ClientConfig got = controller.getConfig();
        ClientConfig answered = (ClientConfig) controller.saveDaylight(request("10")).getBody();
        controller.setHueEnabled(Map.of("enabled", true));
        ClientConfig again = controller.getConfig();

        ArgumentCaptor<ClientConfig> broadcast = ArgumentCaptor.forClass(ClientConfig.class);
        verify(sseService, times(2)).broadcastConfig(broadcast.capture());
        ClientConfig event = broadcast.getAllValues().get(0);
        assertEquals(answered, event);
        List<Long> seqs = List.of(got.revision().seq(), answered.revision().seq(),
                broadcast.getAllValues().get(1).revision().seq(), again.revision().seq());
        assertEquals(List.of(1L, 2L, 3L, 4L), seqs);
        assertEquals(1, List.of(got, answered, event, again).stream()
                .map(config -> config.revision().bootId()).distinct().count());
    }

    @DisplayName("A read waits for a change being made, so it is stamped after that change's own snapshot")
    @Test
    public void readWaitsForChangeInProgress() throws Exception {
        Thread save = new Thread(() -> save("10"));
        AtomicReference<ClientConfig> read = new AtomicReference<>();
        Thread reader = new Thread(() -> read.set(controller.getConfig()));
        save.start();
        assertTrue(firstSnapshotTaken.await(WAIT_SECONDS, TimeUnit.SECONDS));

        reader.start();
        // Without the lock the read finishes at once; with it the read is held until the change is done.
        while (reader.isAlive() && reader.getState() != Thread.State.BLOCKED) {
            Thread.onSpinWait();
        }
        releaseFirstSnapshot.countDown();
        save.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
        reader.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
        assertFalse(save.isAlive());
        assertFalse(reader.isAlive());

        ClientConfig answer = (ClientConfig) answers.get("10").getBody();
        assertTrue(answer.revision().seq() < read.get().revision().seq());
        assertEquals(configWith("10"), read.get().withRevision(null));
    }

    @DisplayName("A restarted server has another boot id, so a client takes its restarted numbering")
    @Test
    public void bootIdIsNewForEachController() {
        releaseFirstSnapshot.countDown();
        ConfigController other =
                new ConfigController(new ConfigService(), sseService, viewService, clientConfigService);

        ClientConfig before = controller.getConfig();
        controller.getConfig();
        ClientConfig restarted = other.getConfig();

        assertFalse(before.revision().bootId().equals(restarted.revision().bootId()));
        assertEquals(1, restarted.revision().seq());
    }

    private void save(String latitude) {
        try {
            answers.put(latitude, controller.saveDaylight(request(latitude)));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
