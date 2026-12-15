package gregochr.commands;

import gregochr.lights.Playback;
import gregochr.lights.PlaybackLights;
import gregochr.services.config.ConfigService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class PlexCommand {
    private static final Logger LOGGER = LogManager.getLogger(PlexCommand.class);

    private final PlexEvent plexEvent;
    private final String event;
    private final String title;
    private final int duration;
    private final PlexMediaType mediaType;
    private final Playback playback;
    private final boolean skipLights;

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
        this.plexEvent = plexEvent;
        this.event = plexEvent.getEvent();
        this.title = title;
        this.duration = duration;
        this.mediaType = mediaType;
        this.playback = playback;
        this.skipLights = skipLights;
    }

    public PlexCommand(String unknownEvent, PlexMediaType mediaType) {
        this.plexEvent = null;
        this.event = unknownEvent;
        this.title = "";
        this.duration = 0;
        this.mediaType = mediaType;
        this.playback = Playback.unknown();
        this.skipLights = false;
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
        return "[ Event: %s, Title: %s, Duration: %d, Type: %s ]".formatted(
                this.event, this.title, this.duration,
                this.mediaType != null ? this.mediaType.getType() : "unknown");
    }

    /** Legacy form of {@link #run}: true only when a scene was activated. */
    public boolean execute(PlaybackLights lights, ConfigService configService,
            PlexCommandConfig plexCommandConfig) {
        return run(lights, configService, plexCommandConfig).isApplied();
    }

    /**
     * Runs the command and reports what happened. The checks run in order: an unsupported event first (it never
     * touches the lights whatever the Hue switch says), then Hue disabled, an unknown media type, the per-type rule,
     * the playback's skip flag, and finally the lights themselves.
     */
    public PlexOutcome run(PlaybackLights lights, ConfigService configService,
            PlexCommandConfig plexCommandConfig) {
        if (plexEvent == null) {
            LOGGER.debug("[ Ignoring unrecognized Plex event: {} ]", this);
            return PlexOutcome.of(PlexOutcome.Kind.IGNORED_UNSUPPORTED);
        }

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

        LOGGER.info("[ Executing Plex {} Command: {} ]", plexEvent.name(), this);
        return lights.handle(plexEvent, playback);
    }
}
