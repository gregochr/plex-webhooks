package gregochr.lights;

import gregochr.services.config.PropertiesUpdatedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("Lighting Settings Tests")
public class LightingSettingsTest {
    private LightingSettings settings;

    @BeforeEach
    public void setUp() {
        settings = new LightingSettings("rooms/lounge", "lounge_film", "lounge_bright");
    }

    private void update(Map<String, String> updates) {
        settings.onPropertiesUpdated(new PropertiesUpdatedEvent(this, updates));
    }

    @DisplayName("It starts with the configured group and scenes")
    @Test
    public void startsWithTheConfiguredValues() {
        assertEquals("rooms/lounge", settings.getGroup());
        assertEquals("lounge_film", settings.getStartScene());
        assertEquals("lounge_bright", settings.getStopScene());
    }

    @DisplayName("A hot reload of the group changes only the group")
    @Test
    public void reloadsTheGroup() {
        update(Map.of("hue.group", "zones/guest_room"));

        assertEquals("zones/guest_room", settings.getGroup());
        assertEquals("lounge_film", settings.getStartScene());
        assertEquals("lounge_bright", settings.getStopScene());
    }

    @DisplayName("A hot reload of the start scene changes only the start scene")
    @Test
    public void reloadsTheStartScene() {
        update(Map.of("hue.start-scene", "lounge_dim"));

        assertEquals("rooms/lounge", settings.getGroup());
        assertEquals("lounge_dim", settings.getStartScene());
        assertEquals("lounge_bright", settings.getStopScene());
    }

    @DisplayName("A hot reload of the stop scene changes only the stop scene")
    @Test
    public void reloadsTheStopScene() {
        update(Map.of("hue.stop-scene", "lounge_relax"));

        assertEquals("rooms/lounge", settings.getGroup());
        assertEquals("lounge_film", settings.getStartScene());
        assertEquals("lounge_relax", settings.getStopScene());
    }

    @DisplayName("An update of other properties changes nothing")
    @Test
    public void ignoresOtherProperties() {
        update(Map.of("daylight.zone", "Europe/Paris"));

        assertEquals("rooms/lounge", settings.getGroup());
        assertEquals("lounge_film", settings.getStartScene());
        assertEquals("lounge_bright", settings.getStopScene());
    }
}
