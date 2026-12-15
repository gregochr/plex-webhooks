package gregochr.commands;

import java.util.Arrays;
import java.util.Optional;

/**
 * The kinds of media a Plex event can be about. The type name is the value Plex sends in the payload and the
 * middle part of the {@code plex.<type>-<event>-enabled} property keys.
 */
public enum PlexMediaType {
    MOVIE("movie"),
    EPISODE("episode"),
    CLIP("clip"),
    TRACK("track"),
    PHOTO("photo");

    private final String type;

    PlexMediaType(String type) {
        this.type = type;
    }

    public String getType() {
        return type;
    }

    /**
     * Finds the media type for a Plex type name.
     *
     * @param type the name as Plex sends it, such as {@code movie}
     * @return the matching type, or empty if it is not known
     */
    public static Optional<PlexMediaType> fromType(String type) {
        return Arrays.stream(values())
                .filter(t -> t.type.equals(type))
                .findFirst();
    }
}
