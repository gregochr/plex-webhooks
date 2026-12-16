package gregochr.commands;

import java.util.Arrays;
import java.util.Optional;

/** The Plex events CineLight acts on. What each one does to the lights is in {@code PlaybackLights}. */
public enum PlexEvent {
    PLAY("media.play"),
    RESUME("media.resume"),
    STOP("media.stop"),
    PAUSE("media.pause"),
    SCROBBLE("media.scrobble");

    private final String event;

    PlexEvent(String event) {
        this.event = event;
    }

    public String getEvent() {
        return event;
    }

    /**
     * Finds the event for a Plex webhook event name.
     *
     * @param event the name as Plex sends it, such as {@code media.play}
     * @return the matching event, or empty if it is not one CineLight acts on
     */
    public static Optional<PlexEvent> fromEvent(String event) {
        return Arrays.stream(values())
                .filter(e -> e.event.equals(event))
                .findFirst();
    }
}
