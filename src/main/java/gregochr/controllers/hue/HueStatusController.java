package gregochr.controllers.hue;

import gregochr.homecontrol.BridgeStatus;
import gregochr.homecontrol.HomeControlHue;
import gregochr.services.ScheduledTaskManager;
import gregochr.services.config.ConfigService;
import gregochr.services.config.PropertiesUpdatedEvent;
import gregochr.services.sse.SseService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The Hue status the dashboard shows, read from hue-service's {@code bridge/home} state. CineLight no longer holds a
 * bridge address or key: {@code hubAddress} is hue-service's URL, {@code hubId} the bridge's hashed id, and
 * {@code applicationKeySet} is false only while the bridge has refused hue-service's key.
 */
@RestController
@RequestMapping("/api/hue")
public class HueStatusController {
    private static final Logger LOGGER = LogManager.getLogger(HueStatusController.class);

    private final HomeControlHue homeControlHue;
    private final ConfigService configService;
    private final SseService sseService;
    private final ScheduledTaskManager scheduledTaskManager;
    private final Clock clock;

    public HueStatusController(
            HomeControlHue homeControlHue,
            ConfigService configService,
            SseService sseService,
            @Value("${hue.status-interval}") long intervalMs,
            TaskScheduler taskScheduler,
            Clock clock) {
        this.homeControlHue = homeControlHue;
        this.configService = configService;
        this.sseService = sseService;
        this.clock = clock;
        this.scheduledTaskManager = new ScheduledTaskManager(taskScheduler, clock,
                intervalMs, "hue.status-interval", "hue status broadcast", this::broadcastStatus, LOGGER);
    }

    @PostConstruct
    public void init() {
        scheduledTaskManager.start();
    }

    @PreDestroy
    public void destroy() {
        scheduledTaskManager.shutdown();
    }

    @EventListener
    public void onPropertiesUpdated(PropertiesUpdatedEvent event) {
        scheduledTaskManager.onPropertiesUpdated(event);
    }

    @GetMapping("/status")
    public Map<String, Object> getStatus() {
        return buildStatus();
    }

    @GetMapping("/test-connection")
    public Map<String, Object> testConnectionEndpoint() {
        Optional<BridgeStatus> status = homeControlHue.bridgeStatus();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("connected", status.map(BridgeStatus::online).orElse(false));
        body.put("hubId", status.map(BridgeStatus::id).orElse(null));
        return body;
    }

    public void broadcastStatus() {
        if (sseService.getClientCount() == 0) {
            return;
        }
        sseService.broadcastHueStatus(buildStatus());
    }

    private Map<String, Object> buildStatus() {
        Optional<BridgeStatus> status = homeControlHue.bridgeStatus();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("hubAddress", homeControlHue.baseUrl());
        body.put("hubId", status.map(BridgeStatus::id).orElse(null));
        body.put("applicationKeySet", status.map(s -> !s.keyRejected()).orElse(true));
        body.put("integrationEnabled", configService.isHueIntegrationEnabled());
        body.put("connected", status.map(BridgeStatus::online).orElse(false));
        body.put("timestamp", clock.instant().toString());
        return body;
    }
}
