package gregochr.commands.execution;

import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexOutcome;
import gregochr.lights.DaylightGate;
import gregochr.lights.Playback;
import gregochr.lights.PlaybackLights;
import gregochr.services.config.ConfigService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * One Plex event to act on: the event, the media it is about, and the playback it carries. {@link #run} decides
 * whether it changes the lights.
 */
public class PlexCommand {
    private static final Logger LOGGER = LogManager.getLogger(PlexCommand.class);

    private final PlexEvent plexEvent;
    private final String event;
    private final String title;
    private final int duration;
    private final PlexMediaType mediaType;
    private final Playback playback;
    private final boolean skipLights;
    private final boolean recallOnly;

    /**
     * A command for a recognised event with no playback details and no skipped lights.
     *
     * @param plexEvent the recognised event
     * @param title the media title
     * @param duration the media length
     * @param mediaType the media type, may be null
     */
    public PlexCommand(PlexEvent plexEvent, String title, int duration, PlexMediaType mediaType) {
        this(plexEvent, title, duration, mediaType, Playback.unknown(), false);
    }

    /**
     * A command for a recognised event.
     *
     * @param playback   the item id, position and length the event carries
     * @param skipLights true when the playback asked for no dimming ("Dim the lights" off)
     */
    public PlexCommand(PlexEvent plexEvent, String title, int duration, PlexMediaType mediaType, Playback playback,
            boolean skipLights) {
        this(plexEvent, title, duration, mediaType, playback, skipLights, false);
    }

    /**
     * A command for a recognised event.
     *
     * @param recallOnly true for a synthetic event (the Debug endpoint) that recalls a scene but stays outside the
     *                   playback session
     */
    public PlexCommand(PlexEvent plexEvent, String title, int duration, PlexMediaType mediaType, Playback playback,
            boolean skipLights, boolean recallOnly) {
        this.recallOnly = recallOnly;
        this.plexEvent = plexEvent;
        this.event = plexEvent.getEvent();
        this.title = title;
        this.duration = duration;
        this.mediaType = mediaType;
        this.playback = playback;
        this.skipLights = skipLights;
    }

    /**
     * A command for an event name CineLight does not act on. {@link #run} ignores it.
     *
     * @param unknownEvent the event name as Plex sent it
     * @param mediaType the media type, may be null
     */
    public PlexCommand(String unknownEvent, PlexMediaType mediaType) {
        this.plexEvent = null;
        this.event = unknownEvent;
        this.title = "";
        this.duration = 0;
        this.mediaType = mediaType;
        this.playback = Playback.unknown();
        this.skipLights = false;
        this.recallOnly = false;
    }

    public String getEvent() {
        return event;
    }

    public PlexEvent getPlexEvent() {
        return plexEvent;
    }

    public String getTitle() {
        return title;
    }

    public int getDuration() {
        return duration;
    }

    public PlexMediaType getMediaType() {
        return mediaType;
    }

    @Override
    public String toString() {
        // The title is not logged: nothing about what someone watches belongs in a log.
        return "[ Event: %s, Duration: %d, Type: %s ]".formatted(
                this.event, this.duration,
                this.mediaType != null ? this.mediaType.getType() : "unknown");
    }

    /** Legacy form of {@link #run}: true only when a scene was activated. */
    public boolean execute(PlaybackLights lights, ConfigService configService,
            PlexCommandConfig plexCommandConfig, DaylightGate daylightGate) {
        return run(lights, configService, plexCommandConfig, daylightGate).isApplied();
    }

    /**
     * Runs the command and reports what happened. The checks run in order: an unsupported event first (it never
     * touches the lights whatever the Hue switch says), then Hue disabled, an unknown media type, the per-type rule,
     * the playback's skip flag, the daylight gate (a real {@code media.play} or {@code media.resume}, the two events
     * that dim, and never a Debug recall) and finally the lights themselves. A {@code media.stop} ends its playback
     * session whatever the checks say; they only stop its recall.
     */
    public PlexOutcome run(PlaybackLights lights, ConfigService configService,
            PlexCommandConfig plexCommandConfig, DaylightGate daylightGate) {
        if (plexEvent == null) {
            LOGGER.debug("[ Ignoring unrecognized Plex event: {} ]", this);
            return PlexOutcome.of(PlexOutcome.Kind.IGNORED_UNSUPPORTED);
        }

        PlexOutcome refused = refusal(configService, plexCommandConfig, daylightGate);
        if (plexEvent == PlexEvent.STOP && !recallOnly) {
            return lights.stop(playback, refused);
        }
        if (refused != null) {
            return refused;
        }

        LOGGER.info("[ Executing Plex {} Command: {} ]", plexEvent.name(), this);
        return recallOnly ? lights.recallOnly(plexEvent) : lights.handle(plexEvent, playback);
    }

    /** Why the lights must not act on this event, or null when they may. */
    private PlexOutcome refusal(ConfigService configService, PlexCommandConfig plexCommandConfig,
            DaylightGate daylightGate) {
        if (!configService.isHueIntegrationEnabled()) {
            LOGGER.info("[ Hue integration disabled, skipping ]");
            return PlexOutcome.of(PlexOutcome.Kind.IGNORED_HUE_DISABLED);
        }

        if (mediaType == null) {
            LOGGER.info("[ Plex {} command has an unknown media type, skipping ]", plexEvent.name());
            return PlexOutcome.of(PlexOutcome.Kind.IGNORED_UNKNOWN_TYPE);
        }

        if (!plexCommandConfig.isCommandEnabled(plexEvent, mediaType)) {
            LOGGER.info("[ Plex {} command disabled for type {}, skipping ]", plexEvent.name(), mediaType);
            return PlexOutcome.of(PlexOutcome.Kind.IGNORED_RULE_OFF);
        }

        if (skipLights) {
            LOGGER.info("[ Plex {} command skipped: the playback asked for no dimming ]", plexEvent.name());
            return PlexOutcome.of(PlexOutcome.Kind.IGNORED_SKIP_FLAG);
        }

        if (dims() && daylightGate.isDaylight()) {
            LOGGER.info("[ Plex {} command skipped: it is daylight ]", plexEvent.name());
            return PlexOutcome.of(PlexOutcome.Kind.IGNORED_DAYLIGHT);
        }
        return null;
    }

    /** True for a real {@code media.play} or {@code media.resume}: the events that dim, and never a Debug recall. */
    private boolean dims() {
        return !recallOnly && (plexEvent == PlexEvent.PLAY || plexEvent == PlexEvent.RESUME);
    }
}
