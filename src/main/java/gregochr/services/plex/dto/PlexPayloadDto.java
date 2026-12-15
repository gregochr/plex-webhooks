package gregochr.services.plex.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A Plex-format webhook payload (CineFilm sends the same).
 *
 * @param event      the event, such as {@code media.play}
 * @param metadata   the item
 * @param player     the player
 * @param skipLights true when this playback asked for no dimming ("Dim the lights" off): CineFilm's proposed
 *                   top-level boolean {@code skipLights}, present on every event of such a playback and absent
 *                   otherwise; absent reads as false
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PlexPayloadDto(String event, @JsonProperty("Metadata") PlexMetadataDto metadata,
        @JsonProperty("Player") PlexPlayerDto player, Boolean skipLights) {

    /**
     * Creates a payload with {@code skipLights} false.
     *
     * @param event the event, such as {@code media.play}
     * @param metadata the item
     * @param player the player
     */
    public PlexPayloadDto(String event, PlexMetadataDto metadata, PlexPlayerDto player) {
        this(event, metadata, player, Boolean.FALSE);
    }

    /**
     * Creates a payload with no player and {@code skipLights} false.
     *
     * @param event the event, such as {@code media.play}
     * @param metadata the item
     */
    public PlexPayloadDto(String event, PlexMetadataDto metadata) {
        this(event, metadata, null, Boolean.FALSE);
    }

    /** The flag as a primitive: absent or null reads as false. */
    public boolean skipsLights() {
        return Boolean.TRUE.equals(skipLights);
    }

    @Override
    public String toString() {
        return "[ Event: %s, %s ]".formatted(event, metadata);
    }
}
