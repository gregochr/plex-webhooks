package gregochr.lights;

import gregochr.commands.PlexEvent;
import gregochr.commands.PlexOutcome;
import gregochr.homecontrol.HomeControlHue;
import gregochr.homecontrol.HueResult;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * What the lights do for each playback event (docs/STEP-9.md section 4 in home-control), through hue-service.
 *
 * <p>CineLight remembers one <b>playback session</b>: it starts with a {@code media.play} and ends with
 * {@code media.stop}. The session holds the {@code ratingKey} it has already seen play and the one it has restored,
 * and both are cleared by a {@code media.stop} and by a {@code media.play} of a different item. It also remembers
 * when its own last restore ends, across sessions.
 *
 * <ul>
 * <li>{@code media.play}, the first of an item in a session: snapshot the room (unless the start scene is already
 *     active, or CineLight's own restore is still fading), then recall the start scene.</li>
 * <li>{@code media.resume}: recall the start scene.</li>
 * <li>{@code media.pause}: recall the stop scene, which also cancels a fade-back.</li>
 * <li>{@code media.scrobble}, the credits: restore over what is left of the film; with no snapshot, recall the stop
 *     scene.</li>
 * <li>{@code media.stop}: recall the stop scene, and end the session.</li>
 * </ul>
 * After the restore, {@code media.resume}, a repeated {@code media.play}, a repeated {@code media.scrobble} and
 * {@code media.stop} of the same item do nothing: the film is ending, so the room is not dimmed again and the fade
 * is not cut. Only {@code media.pause} still recalls the stop scene.
 *
 * <p>Events are handled one at a time: each waits for the previous one's calls, so two webhooks can never reorder the
 * session or the lights. The calls run on the webhook's thread, as the Plex path always has; every failure is an
 * outcome, never an exception.
 */
@Component
public class PlaybackLights {
    private static final Logger LOGGER = LogManager.getLogger(PlaybackLights.class);

    /** The fade into the start and stop scenes (STEP-9 section 4). */
    static final int TRANSITION_MS = 10_000;

    private final HomeControlHue hue;
    private final LightingSettings settings;
    private final Clock clock;
    private final Object lock = new Object();
    /** The item the session has seen play, so a repeated play of it never snapshots again. */
    private String playedKey;
    /** The item the session has restored, so the film's end leaves the room alone. */
    private String restoredKey;
    /** When CineLight's own last restore ends, in epoch milliseconds; 0 when none is fading. */
    private long restoreEndsAtMillis;

    public PlaybackLights(HomeControlHue hue, LightingSettings settings, Clock clock) {
        this.hue = hue;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * Applies one event.
     *
     * @param event    the event
     * @param playback what the event says about its playback
     * @return what happened
     */
    public PlexOutcome handle(PlexEvent event, Playback playback) {
        synchronized (lock) {
            String key = playback.key();
            return switch (event) {
                case PLAY -> play(key);
                case RESUME -> restoredKey(key) ? unchanged() : recall(settings.getStartScene());
                case PAUSE -> recall(settings.getStopScene());
                case SCROBBLE -> restoredKey(key) ? unchanged() : creditsRestore(key, playback);
                case STOP -> stop(key);
            };
        }
    }

    private PlexOutcome play(String key) {
        if (differs(playedKey, key) || differs(restoredKey, key)) {
            playedKey = null;
            restoredKey = null;
        }
        if (restoredKey(key)) {
            return unchanged();
        }
        if (!key.equals(playedKey)) {
            playedKey = key;
            snapshotIfNeeded();
        }
        return recall(settings.getStartScene());
    }

    private void snapshotIfNeeded() {
        String group = settings.getGroup();
        if (clock.millis() < restoreEndsAtMillis) {
            LOGGER.info("[ Not snapshotting {}: CineLight's own restore is still fading ]", group);
            return;
        }
        if (hue.activeScene(group).filter(settings.getStartScene()::equals).isPresent()) {
            LOGGER.info("[ Not snapshotting {}: the start scene is already active ]", group);
            return;
        }
        HueResult result = hue.snapshot(group);
        if (!result.ok()) {
            LOGGER.warn("[ Snapshot of {} failed ({}), dimming without one ]", group, result);
        }
    }

    private PlexOutcome creditsRestore(String key, Playback playback) {
        Long position = playback.viewOffset();
        long duration = playback.duration();
        if (position == null || duration <= 0) {
            LOGGER.warn("[ The credits event has no usable position or length, recalling the stop scene ]");
            return stopSceneAfterCredits(key);
        }
        long clamped = Math.clamp(position, 0, duration);
        HueResult result = hue.restore(settings.getGroup(), clamped, duration);
        if (result.ok()) {
            restoredKey = key;
            restoreEndsAtMillis = clock.millis() + (duration - clamped);
            return PlexOutcome.restored();
        }
        if (result.isNoSnapshot()) {
            LOGGER.info("[ No snapshot to restore, recalling the stop scene ]");
            return stopSceneAfterCredits(key);
        }
        LOGGER.warn("[ Restore of {} failed: {} ]", settings.getGroup(), result);
        return PlexOutcome.of(PlexOutcome.Kind.FAILED);
    }

    private PlexOutcome stopSceneAfterCredits(String key) {
        PlexOutcome outcome = recall(settings.getStopScene());
        if (outcome.isApplied()) {
            restoredKey = key;
        }
        return outcome;
    }

    private PlexOutcome stop(String key) {
        boolean restored = restoredKey(key);
        playedKey = null;
        restoredKey = null;
        return restored ? unchanged() : recall(settings.getStopScene());
    }

    private PlexOutcome recall(String sceneKey) {
        HueResult result = hue.recallScene(sceneKey, TRANSITION_MS);
        if (!result.ok()) {
            LOGGER.warn("[ Recall of scene {} failed: {} ]", sceneKey, result);
            return PlexOutcome.of(PlexOutcome.Kind.FAILED);
        }
        // A recall replaces a restore that is still queued or fading, so nothing of CineLight's is fading any more.
        restoreEndsAtMillis = 0;
        return PlexOutcome.applied(sceneKey);
    }

    private boolean restoredKey(String key) {
        return key.equals(restoredKey);
    }

    private static boolean differs(String remembered, String key) {
        return remembered != null && !remembered.equals(key);
    }

    private static PlexOutcome unchanged() {
        return PlexOutcome.of(PlexOutcome.Kind.IGNORED_NO_CHANGE);
    }
}
