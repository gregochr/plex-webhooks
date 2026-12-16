package gregochr.controllers;

import gregochr.lights.DaylightRules;
import gregochr.services.config.view.ClientConfig;
import gregochr.services.config.view.ClientConfigService;
import gregochr.services.config.ConfigService;
import gregochr.services.config.view.ConfigurationViewService;
import gregochr.services.sse.SseService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * REST endpoints under {@code /api/config}: read the dashboard configuration and change the Hue switch,
 * the Plex command rules, the Hue scenes and other settings. Every change is broadcast to dashboards over SSE.
 */
@RestController
@RequestMapping("/api/config")
public class ConfigController {

    private final ConfigService configService;
    private final SseService sseService;
    private final ConfigurationViewService configurationViewService;
    private final ClientConfigService clientConfigService;
    /**
     * Held while a change is made, the snapshot of it is taken and the {@code config} event is queued, so that the
     * events leave in the order the changes were made (a dashboard keeps the newest and drops what an event has
     * overtaken). Queuing is quick: the sending itself is done by {@link SseService}'s one ordered dispatcher, off
     * this lock.
     */
    private final Object changeOrder = new Object();
    /** Made at startup: a client that sees it change knows the server restarted and {@code seq} began again. */
    private final String bootId = UUID.randomUUID().toString();
    private final AtomicLong seq = new AtomicLong();

    /** A change to the configuration, made under {@link #changeOrder}. */
    @FunctionalInterface
    private interface Change {
        void apply() throws IOException;
    }

    /**
     * Creates the controller.
     *
     * @param configService the store the Hue switch is written to
     * @param sseService broadcasts the new configuration to connected dashboards
     * @param configurationViewService validates and saves property changes
     * @param clientConfigService builds the dashboard configuration snapshot
     */
    public ConfigController(ConfigService configService, SseService sseService,
                            ConfigurationViewService configurationViewService,
                            ClientConfigService clientConfigService) {
        this.configService = configService;
        this.sseService = sseService;
        this.configurationViewService = configurationViewService;
        this.clientConfigService = clientConfigService;
    }

    /** The dashboard configuration; the same shape the {@code config} SSE event carries. Credential-free. */
    @GetMapping
    public ClientConfig getConfig() {
        synchronized (changeOrder) {
            return stampedSnapshot();
        }
    }

    /**
     * Switches the Hue integration on or off: {@code PUT /api/config/hue-enabled} with a body such as
     * {@code {"enabled": false}} (a missing {@code enabled} means true).
     * Returns the new configuration and broadcasts it.
     */
    @PutMapping("/hue-enabled")
    public ClientConfig setHueEnabled(@RequestBody Map<String, Boolean> body) {
        boolean enabled = body.getOrDefault("enabled", true);

        synchronized (changeOrder) {
            configService.setHueIntegrationEnabled(enabled);
            return snapshotAndBroadcast();
        }
    }

    /** Makes a change, takes the snapshot of the result and queues its event, in that order, as one step. */
    private ClientConfig changeAndBroadcast(Change change) throws IOException {
        synchronized (changeOrder) {
            change.apply();
            return snapshotAndBroadcast();
        }
    }

    /**
     * A snapshot of the configuration, numbered. Every configuration the server hands out (this endpoint's answer,
     * every save's answer, every {@code config} event) is stamped here, one number per snapshot under
     * {@link #changeOrder}, so a dashboard that gets two of them, through whichever channel and in whatever order,
     * can tell which is newer. Only under {@link #changeOrder}.
     */
    private ClientConfig stampedSnapshot() {
        return clientConfigService.snapshot().withRevision(new ClientConfig.Revision(bootId, seq.incrementAndGet()));
    }

    /** Only under {@link #changeOrder}. */
    private ClientConfig snapshotAndBroadcast() {
        ClientConfig config = stampedSnapshot();
        sseService.broadcastConfig(config);
        return config;
    }

    /**
     * Saves the Plex command on/off rules for one media type: {@code PUT /api/config/plex-commands/{mediaType}}
     * with a map of rule key to boolean. Keys that do not belong to the media type are ignored. Returns 404 for an
     * unknown media type, otherwise 200 with the request body, and broadcasts the new configuration.
     */
    @PutMapping("/plex-commands/{mediaType}")
    public ResponseEntity<Map<String, Boolean>> savePlexCommands(
            @PathVariable String mediaType,
            @RequestBody Map<String, Boolean> body) throws IOException {
        if (!configurationViewService.isValidMediaType(mediaType)) {
            return ResponseEntity.notFound().build();
        }

        Set<String> allowedKeys = ConfigurationViewService.plexCommandKeys(mediaType);
        Map<String, String> updates = new LinkedHashMap<>();
        for (Map.Entry<String, Boolean> entry : body.entrySet()) {
            if (allowedKeys.contains(entry.getKey())) {
                updates.put(entry.getKey(), String.valueOf(entry.getValue()));
            }
        }

        changeAndBroadcast(() -> configurationViewService.saveProperties(updates));

        return ResponseEntity.ok(body);
    }

    /**
     * Saves one Hue scene choice: {@code PUT /api/config/hue-scene} with {@code key} (the setting) and
     * {@code sceneId}. Returns 400 when either is missing or not valid, otherwise 200 with the saved pair, and
     * broadcasts the new configuration.
     */
    @PutMapping("/hue-scene")
    public ResponseEntity<Map<String, String>> saveHueScene(@RequestBody Map<String, String> body) throws IOException {
        String key = body.get("key");
        String sceneId = body.get("sceneId");
        if (key == null || sceneId == null || !configurationViewService.isValidSceneKey(key)
                || !configurationViewService.isValidSceneId(sceneId)) {
            return ResponseEntity.badRequest().build();
        }

        changeAndBroadcast(() -> configurationViewService.saveProperties(Map.of(key, sceneId)));

        return ResponseEntity.ok(Map.of("key", key, "sceneId", sceneId));
    }

    /**
     * The daylight gate's five settings, as the dashboard form sends them.
     *
     * @param enabled       whether the gate is on
     * @param latitude      degrees north, as typed
     * @param longitude     degrees east, as typed
     * @param offsetMinutes minutes after sunrise and before sunset that already count as dark, as typed
     * @param zone          the time zone id, as typed
     */
    public record DaylightRequest(Boolean enabled, String latitude, String longitude, String offsetMinutes,
            String zone) {
    }

    /**
     * Saves the daylight gate's settings: {@code PUT /api/config/daylight} with {@code enabled},
     * {@code latitude}, {@code longitude}, {@code offsetMinutes} and {@code zone}. All five are written in one save,
     * so the gate reloads them together. The rules are {@link DaylightRules}, the same ones the gate reads its
     * settings with: switching it off needs nothing else, switching it on needs valid coordinates (and a valid
     * offset and zone when given). Otherwise returns 400 with {@code {"field": "daylight.latitude", "message": ...}}
     * naming the first bad setting (never its value) and writes nothing. On success returns the new configuration
     * and broadcasts it.
     */
    @PutMapping("/daylight")
    public ResponseEntity<Object> saveDaylight(@RequestBody DaylightRequest body) throws IOException {
        Map<String, String> updates;
        try {
            updates = DaylightRules.checkedUpdates(body.enabled(), body.latitude(), body.longitude(),
                    body.offsetMinutes(), body.zone());
        } catch (DaylightRules.Invalid e) {
            return ResponseEntity.badRequest().body(Map.of("field", e.key(), "message", e.getMessage()));
        }

        return ResponseEntity.ok(changeAndBroadcast(() -> configurationViewService.saveProperties(updates)));
    }

    /**
     * Saves a batch of settings: {@code PUT /api/config/properties} with a map of property key to value. Unknown keys
     * are ignored; a known key with an invalid value, or a body with no known keys, returns 400. Otherwise returns 200
     * with the saved entries.
     */
    @PutMapping("/properties")
    public ResponseEntity<Map<String, String>> saveProperties(
            @RequestBody Map<String, String> body) throws IOException {
        Map<String, String> updates = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : body.entrySet()) {
            if (configurationViewService.getValidPropertyKeys().contains(entry.getKey())) {
                if (!configurationViewService.isValidPropertyValue(entry.getKey(), entry.getValue())) {
                    return ResponseEntity.badRequest().build();
                }
                updates.put(entry.getKey(), entry.getValue());
            }
        }

        if (updates.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        configurationViewService.saveProperties(updates);

        return ResponseEntity.ok(updates);
    }
}
