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

import java.io.IOException;
import java.util.List;
import java.util.Map;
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
        ConfigurationViewService viewService = mock(ConfigurationViewService.class);
        for (String latitude : List.of("10", "11")) {
            doAnswer(invocation -> {
                written.set(latitude);
                return null;
            }).when(viewService).saveProperties(eq(DaylightRules.checkedUpdates(true, latitude, "20", "", "UTC")));
        }
        ClientConfigService clientConfigService = mock(ClientConfigService.class);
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

        ArgumentCaptor<Object> broadcast = ArgumentCaptor.forClass(Object.class);
        verify(sseService, times(2)).broadcastConfig(broadcast.capture());
        assertEquals(List.of(configWith("10"), configWith("11")), broadcast.getAllValues());
    }

    private void save(String latitude) {
        try {
            controller.saveDaylight(request(latitude));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
