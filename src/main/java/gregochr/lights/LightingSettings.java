package gregochr.lights;

import gregochr.services.config.PropertiesUpdatedEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Which room to dim and which scenes to use, hot-reloaded. The scenes are hue-service scene keys
 * ({@code <groupkey>_<scenekey>}, picked from its catalogue) and the group is a path ({@code rooms/lounge}).
 * Each value is a whole-value replacement from one event thread, so volatile fields are enough.
 */
@Component
public class LightingSettings {
    private static final Logger LOGGER = LogManager.getLogger(LightingSettings.class);

    private volatile String group;
    private volatile String startScene;
    private volatile String stopScene;

    /**
     * Creates the settings from their configured values.
     *
     * @param group the room or zone to dim, from {@code hue.group}
     * @param startScene the start scene key, from {@code hue.start-scene}
     * @param stopScene the stop scene key, from {@code hue.stop-scene}
     */
    public LightingSettings(
            @Value("${hue.group}") String group,
            @Value("${hue.start-scene}") String startScene,
            @Value("${hue.stop-scene}") String stopScene) {
        this.group = group;
        this.startScene = startScene;
        this.stopScene = stopScene;
    }

    /**
     * Replaces the group and scenes when {@code hue.group}, {@code hue.start-scene} or {@code hue.stop-scene} change.
     *
     * @param event the settings that were updated
     */
    @EventListener
    public void onPropertiesUpdated(PropertiesUpdatedEvent event) {
        Map<String, String> updates = event.getUpdatedProperties();
        if (updates.containsKey("hue.group")) {
            this.group = updates.get("hue.group");
            LOGGER.info("Hot-reloaded hue.group: {}", this.group);
        }
        if (updates.containsKey("hue.start-scene")) {
            this.startScene = updates.get("hue.start-scene");
            LOGGER.info("Hot-reloaded hue.start-scene: {}", this.startScene);
        }
        if (updates.containsKey("hue.stop-scene")) {
            this.stopScene = updates.get("hue.stop-scene");
            LOGGER.info("Hot-reloaded hue.stop-scene: {}", this.stopScene);
        }
    }

    /** The room or zone CineLight dims, as a path such as {@code rooms/lounge}. */
    public String getGroup() {
        return group;
    }

    /** The key of the scene recalled when a film starts or resumes. */
    public String getStartScene() {
        return startScene;
    }

    /** The key of the scene recalled when a film pauses or stops. */
    public String getStopScene() {
        return stopScene;
    }
}
