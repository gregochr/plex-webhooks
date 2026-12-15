package gregochr.lights;

/**
 * What an event says about the playback it belongs to, in Plex's fields.
 *
 * @param ratingKey  the item's stable id ({@code Metadata.ratingKey}); null or blank when the sender gave none
 * @param viewOffset the position in ms ({@code Metadata.viewOffset}); null when absent
 * @param duration   the length in ms ({@code Metadata.duration}); 0 when absent
 */
public record Playback(String ratingKey, Long viewOffset, long duration) {

    /** A playback with no item id, position or length (a Debug event). */
    public static Playback unknown() {
        return new Playback(null, null, 0);
    }

    /** The session key: the rating key, or an empty string when the sender gave none. */
    String key() {
        return ratingKey == null || ratingKey.isBlank() ? "" : ratingKey;
    }
}
