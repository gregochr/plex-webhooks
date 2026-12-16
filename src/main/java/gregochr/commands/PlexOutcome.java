package gregochr.commands;

/**
 * What happened to a Plex event: whether it changed the lights and, if so, which scene it activated.
 *
 * @param kind    the outcome category
 * @param sceneId the Hue scene that was activated; non-null only for {@link Kind#SCENE_APPLIED}
 */
public record PlexOutcome(Kind kind, String sceneId) {

    /** The ways a Plex event can end. */
    public enum Kind {
        /** The event is not one CineLight acts on (unrecognised event or media type). */
        IGNORED_UNSUPPORTED,
        /** Hue integration is switched off. */
        IGNORED_HUE_DISABLED,
        /** The command named a media type CineLight does not know (for example a bad Debug {@code type}). */
        IGNORED_UNKNOWN_TYPE,
        /** The rule for this event and media type is switched off. */
        IGNORED_RULE_OFF,
        /** The playback asked for no dimming ("Dim the lights" off), so nothing was done. */
        IGNORED_SKIP_FLAG,
        /** It is daylight, so a {@code media.play} or {@code media.resume} left the lights alone (daylight gate). */
        IGNORED_DAYLIGHT,
        /** The playback session says nothing needs doing (the film is ending, or the event repeats one). */
        IGNORED_NO_CHANGE,
        /** The scene was activated. */
        SCENE_APPLIED,
        /** The room is fading back to how it was. */
        RESTORED,
        /** hue-service did not do it, or the Hue path threw. */
        FAILED
    }

    /**
     * Creates an outcome that has no scene.
     *
     * @param kind the outcome category
     * @return the outcome
     */
    public static PlexOutcome of(Kind kind) {
        return new PlexOutcome(kind, null);
    }

    /**
     * Creates the outcome for a scene that was activated.
     *
     * @param sceneId the Hue scene that was activated
     * @return a {@link Kind#SCENE_APPLIED} outcome
     */
    public static PlexOutcome applied(String sceneId) {
        return new PlexOutcome(Kind.SCENE_APPLIED, sceneId);
    }

    /**
     * Creates the outcome for a room that is fading back to how it was.
     *
     * @return a {@link Kind#RESTORED} outcome
     */
    public static PlexOutcome restored() {
        return new PlexOutcome(Kind.RESTORED, null);
    }

    /** True when a scene was activated or a restore started: what the legacy boolean {@code execute} reports. */
    public boolean isApplied() {
        return kind == Kind.SCENE_APPLIED || kind == Kind.RESTORED;
    }
}
