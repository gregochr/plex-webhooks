package gregochr.homecontrol;

import java.util.List;

/**
 * The part of hue-service's {@code GET /v1/catalogue} that CineLight reads.
 *
 * @param rooms  the rooms
 * @param zones  the zones
 * @param scenes the scenes, each naming the group it belongs to
 */
public record HueCatalogue(List<Group> rooms, List<Group> zones, List<Scene> scenes) {

    /**
     * A room or a zone.
     *
     * @param key  the group's key
     * @param name the group's display name
     */
    public record Group(String key, String name) {
    }

    /**
     * A scene.
     *
     * @param key   the scene's key ({@code <groupkey>_<scenekey>})
     * @param name  the scene's name
     * @param group the path of its room or zone, such as {@code rooms/lounge}
     * @param level the mean brightness the scene asks for in percent, or null
     */
    public record Scene(String key, String name, String group, Double level) {
    }
}
