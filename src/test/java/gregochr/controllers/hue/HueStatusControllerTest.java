package gregochr.controllers.hue;

import gregochr.homecontrol.BridgeStatus;
import gregochr.homecontrol.HomeControlHue;
import gregochr.services.config.ConfigService;
import gregochr.services.config.PropertiesUpdatedEvent;
import gregochr.services.sse.SseService;
import gregochr.support.TaskSchedulers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.TaskScheduler;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;

import static gregochr.support.TestClocks.FIXED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@DisplayName("Hue Status Controller Tests")
public class HueStatusControllerTest {

    private static final String BRIDGE_ID = "0123456789abcdef";
    private static final String SERVICE_URL = "http://127.0.0.1:8782";

    private HueStatusController controller;
    private HomeControlHue homeControlHue;
    private ConfigService configService;
    private SseService sseService;
    private ScheduledFuture<Object> scheduledFuture;
    private TaskScheduler scheduler;

    @BeforeEach
    public void setUp() {
        homeControlHue = mock(HomeControlHue.class);
        configService = mock(ConfigService.class);
        sseService = mock(SseService.class);
        scheduledFuture = TaskSchedulers.future();
        scheduler = TaskSchedulers.returning(scheduledFuture, TaskSchedulers.future());
        when(homeControlHue.baseUrl()).thenReturn(SERVICE_URL);
        when(homeControlHue.bridgeStatus()).thenReturn(Optional.of(new BridgeStatus(false, BRIDGE_ID, false)));
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        controller = new HueStatusController(homeControlHue, configService, sseService, 30000, scheduler, FIXED);
    }

    private static Map<String, Object> status(String hubId, boolean keySet, boolean enabled, boolean connected) {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("hubAddress", SERVICE_URL);
        status.put("hubId", hubId);
        status.put("applicationKeySet", keySet);
        status.put("integrationEnabled", enabled);
        status.put("connected", connected);
        status.put("timestamp", "2024-03-15T12:00:00Z");
        return status;
    }

    private static Map<String, Object> status(boolean keySet, boolean enabled, boolean connected) {
        return status(BRIDGE_ID, keySet, enabled, connected);
    }

    @DisplayName("getStatus reports every field, with hue-service's address and the clock's timestamp")
    @Test
    public void testGetStatusReturnsAllFields() {
        assertEquals(status(true, true, false), controller.getStatus());
    }

    @DisplayName("getStatus reports integrationEnabled false when disabled")
    @Test
    public void testGetStatusIntegrationEnabledFalse() {
        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertEquals(status(true, false, false), controller.getStatus());
    }

    @DisplayName("getStatus reports connected true when hue-service says the bridge is online")
    @Test
    public void testGetStatusConnected() {
        when(homeControlHue.bridgeStatus()).thenReturn(Optional.of(new BridgeStatus(true, BRIDGE_ID, false)));

        assertEquals(status(true, true, true), controller.getStatus());
    }

    @DisplayName("getStatus reports the application key as not set while the bridge rejects hue-service's key")
    @Test
    public void testGetStatusKeyRejected() {
        when(homeControlHue.bridgeStatus()).thenReturn(Optional.of(new BridgeStatus(false, BRIDGE_ID, true)));

        assertEquals(status(false, true, false), controller.getStatus());
    }

    @DisplayName("getStatus reports not connected and no hub id when hue-service cannot be read")
    @Test
    public void testGetStatusUnreadable() {
        when(homeControlHue.bridgeStatus()).thenReturn(Optional.empty());

        assertEquals(status(null, true, true, false), controller.getStatus());
    }

    @DisplayName("testConnectionEndpoint returns the hub id and connected false when the bridge is offline")
    @Test
    public void testConnectionEndpointOffline() {
        assertEquals(Map.of("connected", false, "hubId", BRIDGE_ID), controller.testConnectionEndpoint());
    }

    @DisplayName("testConnectionEndpoint returns the hub id and connected true when the bridge is online")
    @Test
    public void testConnectionEndpointOnline() {
        when(homeControlHue.bridgeStatus()).thenReturn(Optional.of(new BridgeStatus(true, BRIDGE_ID, false)));

        assertEquals(Map.of("connected", true, "hubId", BRIDGE_ID), controller.testConnectionEndpoint());
    }

    @DisplayName("testConnectionEndpoint returns connected false and no hub id when hue-service cannot be read")
    @Test
    public void testConnectionEndpointUnreadable() {
        when(homeControlHue.bridgeStatus()).thenReturn(Optional.empty());

        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("connected", false);
        expected.put("hubId", null);
        assertEquals(expected, controller.testConnectionEndpoint());
    }

    @DisplayName("broadcastStatus broadcasts the status when a client is connected")
    @Test
    public void testBroadcastStatusWithClients() {
        when(sseService.getClientCount()).thenReturn(1);

        controller.broadcastStatus();

        verify(sseService).broadcastHueStatus(status(true, true, false));
    }

    @DisplayName("broadcastStatus does not call hue-service or broadcast when no client is connected")
    @Test
    public void testBroadcastStatusNoClients() {
        when(sseService.getClientCount()).thenReturn(0);

        controller.broadcastStatus();

        verify(sseService).getClientCount();
        verifyNoMoreInteractions(sseService);
        verify(homeControlHue, never()).bridgeStatus();
    }

    @DisplayName("init schedules the status broadcast at the configured interval, first run one interval from now")
    @Test
    public void testInitSchedulesBroadcast() {
        when(sseService.getClientCount()).thenReturn(1);

        controller.init();

        ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).scheduleAtFixedRate(
                task.capture(), eq(Instant.parse("2024-03-15T12:00:30Z")), eq(Duration.ofSeconds(30)));
        task.getValue().run();
        verify(sseService).broadcastHueStatus(status(true, true, false));
    }

    @DisplayName("destroy cancels the status broadcast")
    @Test
    public void testDestroyCancelsBroadcast() {
        controller.init();

        controller.destroy();

        verify(scheduledFuture).cancel(false);
    }

    @DisplayName("A status interval update reschedules the broadcast at the new interval")
    @Test
    public void testOnPropertiesUpdatedReschedules() {
        controller.init();

        controller.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("hue.status-interval", "60000")));

        verify(scheduledFuture).cancel(false);
        verify(scheduler).scheduleAtFixedRate(
                ArgumentCaptor.forClass(Runnable.class).capture(),
                eq(Instant.parse("2024-03-15T12:01:00Z")), eq(Duration.ofSeconds(60)));
    }

    @DisplayName("An update to an unrelated key leaves the schedule alone")
    @Test
    public void testOnPropertiesUpdatedIgnoresUnrelatedKeys() {
        controller.init();

        controller.onPropertiesUpdated(
                new PropertiesUpdatedEvent(this, Map.of("sse.heartbeat-interval", "60000")));

        verify(scheduledFuture, never()).cancel(false);
        verify(scheduler).scheduleAtFixedRate(
                ArgumentCaptor.forClass(Runnable.class).capture(),
                eq(Instant.parse("2024-03-15T12:00:30Z")), eq(Duration.ofSeconds(30)));
        verifyNoMoreInteractions(scheduler);
    }
}
