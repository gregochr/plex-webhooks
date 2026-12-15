package gregochr.commands.execution;

import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.lights.Playback;
import gregochr.services.plex.dto.PlexMetadataDto;
import gregochr.services.plex.dto.PlexPayloadDto;

import java.util.Optional;

/** Turns a Plex webhook payload into a {@link PlexCommand}. */
public class PlexCommandFactory {
    private final PlexPayloadDto plexPayload;

    /**
     * Creates the factory for one payload.
     *
     * @param plexPayload the payload received from Plex
     */
    public PlexCommandFactory(PlexPayloadDto plexPayload)  {
        this.plexPayload = plexPayload;
    }

    /**
     * Builds the command for the payload. A payload with no metadata, or an unknown media type, gives a command
     * that {@link PlexCommand#run} ignores; an unknown event name on a known type does too.
     *
     * @return the command
     */
    public PlexCommand getPlexCommand() {
        if (this.plexPayload.metadata() == null) {
            return new PlexCommand(this.plexPayload.event(), null);
        }
        String title = this.plexPayload.metadata().title();
        int duration = this.plexPayload.metadata().duration();
        String type = this.plexPayload.metadata().type();
        String event = this.plexPayload.event();

        Optional<PlexMediaType> mediaType = PlexMediaType.fromType(type);
        if (mediaType.isPresent()) {
            return PlexEvent.fromEvent(event)
                    .map(plexEvent -> new PlexCommand(plexEvent, title, duration, mediaType.get(),
                            playback(this.plexPayload.metadata()), this.plexPayload.skipsLights()))
                    .orElse(new PlexCommand(event, mediaType.get()));
        }
        return new PlexCommand(event, null);
    }

    private static Playback playback(PlexMetadataDto metadata) {
        return new Playback(metadata.ratingKey(), metadata.viewOffset(), metadata.duration());
    }
}
