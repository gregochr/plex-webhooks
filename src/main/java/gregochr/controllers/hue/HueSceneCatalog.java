package gregochr.controllers.hue;

import gregochr.homecontrol.HomeControlHue;
import gregochr.homecontrol.HueCatalogue;
import gregochr.lights.LightingSettings;
import gregochr.services.ScheduledTaskManager;
import gregochr.services.config.ConfigService;
import gregochr.services.config.PropertiesUpdatedEvent;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Scene names, rooms and levels, cached from hue-service's {@code GET /v1/catalogue}.
 *
 * <p>The read runs on its own slow schedule ({@code hue.scene-catalog-interval}, default 5 minutes), once shortly
 * after boot, and after a change of the start or stop scene. No request to CineLight ever triggers it: a public
 * request for an unknown scene key gets {@code null}, not a service call. When hue-service is unreachable the last
 * good catalogue is kept (empty before the first success). Nothing is fetched while Hue integration is switched off.
 *
 * <p>A scene's {@code id} in the dashboard's shape is its hue-service key, and its {@code groupId} is the group's
 * path ({@code rooms/lounge}).
 */
@Component
public class HueSceneCatalog {
    private static final Logger LOGGER = LogManager.getLogger(HueSceneCatalog.class);

    private final HomeControlHue homeControlHue;
    private final ConfigService configService;
    private final LightingSettings lightingSettings;
    private final TaskScheduler taskScheduler;
    private final Clock clock;
    private final ScheduledTaskManager scheduledTaskManager;
    private volatile List<HueSceneSummary> scenes = List.of();
    private volatile Optional<HueCatalogue> catalogue = Optional.empty();
    /** The last scene-group warning, so the same mistake is logged once and not every refresh. */
    private volatile String lastSceneWarning = "";

    /** A scene key and its catalog entry, which is null when the key is not in the catalog. */
    public record Selection(String id, HueSceneSummary summary) {
    }

    /** What {@code GET /api/hue/scenes} returns. */
    public record View(List<HueSceneSummary> scenes, Selection start, Selection stop) {
    }

    /**
     * Creates the catalog and its refresh schedule.
     *
     * @param homeControlHue the client for hue-service
     * @param configService tells whether the Hue integration is switched on
     * @param lightingSettings the configured group and start and stop scenes
     * @param intervalMs how often the catalog is refreshed, in milliseconds
     * @param taskScheduler runs the scheduled and the one-off refreshes
     * @param clock the time source for scheduling
     */
    public HueSceneCatalog(
            HomeControlHue homeControlHue,
            ConfigService configService,
            LightingSettings lightingSettings,
            @Value("${hue.scene-catalog-interval:300000}") long intervalMs,
            TaskScheduler taskScheduler,
            Clock clock) {
        this.homeControlHue = homeControlHue;
        this.configService = configService;
        this.lightingSettings = lightingSettings;
        this.taskScheduler = taskScheduler;
        this.clock = clock;
        this.scheduledTaskManager = new ScheduledTaskManager(taskScheduler, clock, intervalMs,
                "hue.scene-catalog-interval", "hue scene catalog refresh", this::refresh, LOGGER);
    }

    /** Starts the scheduled refresh and queues one refresh shortly after boot. */
    @PostConstruct
    public void init() {
        scheduledTaskManager.start();
        refreshSoon();
    }

    /** Stops the scheduled refresh when the bean is destroyed. */
    @PreDestroy
    public void destroy() {
        scheduledTaskManager.shutdown();
    }

    /**
     * Reapplies the refresh interval when {@code hue.scene-catalog-interval} changes, and queues a refresh when the
     * start or stop scene changes.
     *
     * @param event the settings that were updated
     */
    @EventListener
    public void onPropertiesUpdated(PropertiesUpdatedEvent event) {
        scheduledTaskManager.onPropertiesUpdated(event);
        Map<String, String> updates = event.getUpdatedProperties();
        if (updates.containsKey("hue.start-scene") || updates.containsKey("hue.stop-scene")) {
            refreshSoon();
        }
    }

    /** The cached scenes plus the configured start and stop scenes. Never calls hue-service. */
    public View view() {
        List<HueSceneSummary> current = scenes;
        return new View(current, select(current, lightingSettings.getStartScene()),
                select(current, lightingSettings.getStopScene()));
    }

    /**
     * The cached rooms, zones and scenes as a resource list ({@code {"data":[{id, type, metadata:{name}}]}}), the
     * shape the settings screen's resource browser reads; ids are hue-service keys. Empty before the first
     * successful read.
     */
    public Optional<Map<String, Object>> resources() {
        return catalogue.map(read -> {
            List<Map<String, Object>> data = new ArrayList<>();
            read.rooms().forEach(room -> data.add(resource("rooms/" + room.key(), "room", room.name())));
            read.zones().forEach(zone -> data.add(resource("zones/" + zone.key(), "zone", zone.name())));
            read.scenes().forEach(scene -> data.add(resource(scene.key(), "scene", scene.name())));
            return Map.of("data", data);
        });
    }

    /**
     * Re-reads the catalog from hue-service. Runs on the scheduler, so it must never throw: an exception would
     * cancel every later run of the fixed-rate task.
     */
    public void refresh() {
        if (!configService.isHueIntegrationEnabled()) {
            LOGGER.debug("Hue integration disabled, not refreshing the scene catalog");
            return;
        }
        try {
            Optional<HueCatalogue> read = homeControlHue.catalogue();
            if (read.isEmpty()) {
                LOGGER.warn("hue-service unreachable, keeping the last scene catalog ({} scenes)", scenes.size());
                return;
            }
            catalogue = read;
            scenes = List.copyOf(summaries(read.get()));
            LOGGER.info("Scene catalog refreshed: {} scenes", scenes.size());
            warnOnForeignScenes(read.get());
        } catch (RuntimeException e) {
            LOGGER.warn("Could not refresh the scene catalog, keeping the last one ({} scenes): {}",
                    scenes.size(), e.getMessage());
        }
    }

    /**
     * Warns when the start or stop scene is not one of the dimmed group's own scenes: recalling it would light some
     * other room, and the credits restore would not undo it.
     */
    private void warnOnForeignScenes(HueCatalogue read) {
        String group = lightingSettings.getGroup();
        List<String> problems = new ArrayList<>();
        for (String key : List.of(lightingSettings.getStartScene(), lightingSettings.getStopScene())) {
            Optional<HueCatalogue.Scene> scene = read.scenes().stream()
                    .filter(candidate -> candidate.key().equals(key)).findFirst();
            if (scene.isEmpty()) {
                problems.add("scene " + key + " is not in hue-service's catalogue");
            } else if (!Objects.equals(group, scene.get().group())) {
                problems.add("scene " + key + " belongs to " + scene.get().group() + ", not " + group);
            }
        }
        String warning = String.join("; ", problems);
        if (!warning.isEmpty() && !warning.equals(lastSceneWarning)) {
            LOGGER.warn("[ Check hue.group, hue.start-scene and hue.stop-scene: {} ]", warning);
        }
        lastSceneWarning = warning;
    }

    private void refreshSoon() {
        taskScheduler.schedule(this::refresh, clock.instant());
    }

    private static Map<String, Object> resource(String id, String type, String name) {
        return Map.of("id", id, "type", type, "metadata", Map.of("name", name));
    }

    private static Selection select(List<HueSceneSummary> catalog, String sceneKey) {
        HueSceneSummary summary = catalog.stream()
                .filter(scene -> scene.id().equals(sceneKey))
                .findFirst()
                .orElse(null);
        return new Selection(sceneKey, summary);
    }

    private static List<HueSceneSummary> summaries(HueCatalogue read) {
        Map<String, String> groupNames = new HashMap<>();
        read.rooms().forEach(room -> groupNames.put("rooms/" + room.key(), room.name()));
        read.zones().forEach(zone -> groupNames.put("zones/" + zone.key(), zone.name()));
        List<HueSceneSummary> summaries = new ArrayList<>();
        for (HueCatalogue.Scene scene : read.scenes()) {
            summaries.add(new HueSceneSummary(scene.key(), scene.name(), scene.group(),
                    groupNames.get(scene.group()), groupType(scene.group()),
                    scene.level() == null ? null : Math.toIntExact(Math.round(scene.level()))));
        }
        return summaries;
    }

    private static String groupType(String group) {
        if (group.startsWith("rooms/")) {
            return "room";
        }
        return group.startsWith("zones/") ? "zone" : null;
    }
}
