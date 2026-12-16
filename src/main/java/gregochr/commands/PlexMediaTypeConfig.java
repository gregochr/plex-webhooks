package gregochr.commands;

/**
 * Which Plex events may change the lights for one media type.
 *
 * @param playEnabled whether {@code media.play} acts
 * @param resumeEnabled whether {@code media.resume} acts
 * @param stopEnabled whether {@code media.stop} acts
 * @param pauseEnabled whether {@code media.pause} acts
 * @param scrobbleEnabled whether {@code media.scrobble} acts
 */
public record PlexMediaTypeConfig(
        boolean playEnabled,
        boolean resumeEnabled,
        boolean stopEnabled,
        boolean pauseEnabled,
        boolean scrobbleEnabled) {

    /**
     * Says whether the given event is switched on for this media type.
     *
     * @param event the Plex event
     * @return the flag for that event
     */
    public boolean isEventEnabled(PlexEvent event) {
        return switch (event) {
            case PLAY -> playEnabled;
            case RESUME -> resumeEnabled;
            case STOP -> stopEnabled;
            case PAUSE -> pauseEnabled;
            case SCROBBLE -> scrobbleEnabled;
        };
    }
}
