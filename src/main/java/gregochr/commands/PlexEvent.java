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

    public static Optional<PlexEvent> fromEvent(String event) {
        return Arrays.stream(values())
                .filter(e -> e.event.equals(event))
                .findFirst();
    }
}
