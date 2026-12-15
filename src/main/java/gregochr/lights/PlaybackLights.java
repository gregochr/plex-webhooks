package gregochr.lights;

import gregochr.commands.PlexEvent;
import gregochr.commands.PlexOutcome;
import gregochr.homecontrol.HomeControlHue;
import gregochr.homecontrol.HueResult;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Optional;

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
 * After the restore, {@code media.resume}, a {@code media.play} during the fade, a repeated {@code media.scrobble} and
 * {@code media.stop} of the same item do nothing: the film is ending, so the room is not dimmed again and the fade
 * is not cut. Only {@code media.pause} still recalls the stop scene.
 *
 * <p>A {@code media.play} of an item whose restore has finished fading starts a new session, so a rewatch is dimmed
 * even when the earlier {@code media.stop} never arrived (CineFilm sends fire-and-forget). A {@code media.stop} ends
 * the session even when its rule is off or the playback skips the lights; only its recall is gated.
 *
 * <p>The session lives in memory: a restart of CineLight during the credits loses the restored marker, so a later
 * pause, resume or stop of that item recalls a scene as it would mid-film. The fade itself keeps running in
 * hue-service.
 *
 * <p>This class is thread-safe, and every public method takes one lock, but the lock does not order events:
 * {@code PlaybackService} hands events to a single-thread FIFO queue, which does. Every failure is an outcome, never
 * an exception.
 */
@Component
public class PlaybackLights {
    private static final Logger LOGGER = LogManager.getLogger(PlaybackLights.class);

    /** The fade into the start and stop scenes (STEP-9 section 4). */
    static final int TRANSITION_MS = 10_000;

    /**
     * Slack after a fade or a film ends before a new play counts as a new one: CineLight's clock starts the fade when
     * hue-service answers, and hue-service may start it a little later.
     */
    static final long FADE_END_MARGIN_MS = 5_000;

    private final HomeControlHue hue;
    private final LightingSettings settings;
    private final Clock clock;
    private final Object lock = new Object();
    /** The item the session has seen play, so a repeated play of it never snapshots again. */
    private String playedKey;
    /** The item the session has restored, so the film's end leaves the room alone. */
    private String restoredKey;
    /**
     * When CineLight's own last restore ends, in epoch milliseconds; 0 when none is fading. A recall cancels the fade
     * and resets this, so it answers "is my restore still fading", for the snapshot rule only.
     */
    private long restoreEndsAtMillis;
    /**
     * When the restored item's film ends, in epoch milliseconds: the credits event's time plus what was left of the
     * film. Unlike {@link #restoreEndsAtMillis} a recall (a pause during the credits, the stop scene when there was
     * no snapshot) does not reset it, so a play of the item before then is still the film ending, and a play after
     * it is a rewatch that starts a new session.
     */
    private long sessionEndsAtMillis;

    /**
     * Creates the lights controller.
     *
     * @param hue the client for hue-service
     * @param settings the configured group and scenes
     * @param clock the time source for fade timing
     */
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
                case STOP -> stop(key, null);
            };
        }
    }

    /**
     * Ends the session of a {@code media.stop} and, unless a gate refused it, recalls the stop scene. The session
     * always ends, so a stop whose rule is off still lets the next playback of the item be dimmed.
     *
     * @param playback what the event says about its playback
     * @param gated    why the recall must not happen (the outcome to report), or null when it may
     * @return {@code gated} when given; otherwise what the stop did
     */
    public PlexOutcome stop(Playback playback, PlexOutcome gated) {
        synchronized (lock) {
            return stop(playback.key(), gated);
        }
    }

    /**
     * Recalls the scene an event stands for without touching the session: the Debug endpoint's synthetic events
     * carry no item, so they must not start, restore or end a real playback's session.
     *
     * @param event the event
     * @return what happened
     */
    public PlexOutcome recallOnly(PlexEvent event) {
        synchronized (lock) {
            boolean dim = event == PlexEvent.PLAY || event == PlexEvent.RESUME;
            return recall(dim ? settings.getStartScene() : settings.getStopScene());
        }
    }

    private PlexOutcome play(String key) {
        if (differs(playedKey, key) || differs(restoredKey, key)) {
            playedKey = null;
            restoredKey = null;
        }
        if (restoredKey(key) && clock.millis() >= sessionEndsAtMillis + FADE_END_MARGIN_MS) {
            // The film has ended and the item plays again: a rewatch whose stop was lost or gated.
            // (A stop dropped by a full queue is the same: the session expires on its own end time.)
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
        if (restoreEndsAtMillis > 0 && clock.millis() < restoreEndsAtMillis + FADE_END_MARGIN_MS) {
            LOGGER.info("[ Not snapshotting {}: CineLight's own restore is still fading ]", group);
            return;
        }
        Optional<String> active = hue.activeScene(group);
        if (active.isEmpty()) {
            // A snapshot of a room that may already be at the start scene would restore it dim.
            LOGGER.warn("[ Not snapshotting {}: its state could not be read, dimming without a snapshot ]", group);
            return;
        }
        if (settings.getStartScene().equals(active.get())) {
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
            return stopSceneAfterCredits(key, 0);
        }
        long clamped = Math.clamp(position, 0, duration);
        HueResult result = hue.restore(settings.getGroup(), clamped, duration);
        if (result.ok()) {
            restoredKey = key;
            restoreEndsAtMillis = clock.millis() + (duration - clamped);
            sessionEndsAtMillis = restoreEndsAtMillis;
            return PlexOutcome.restored();
        }
        if (result.isNoSnapshot()) {
            LOGGER.info("[ No snapshot to restore, recalling the stop scene ]");
            return stopSceneAfterCredits(key, duration - clamped);
        }
        LOGGER.warn("[ Restore of {} failed: {} ]", settings.getGroup(), result);
        return PlexOutcome.of(PlexOutcome.Kind.FAILED);
    }

    private PlexOutcome stopSceneAfterCredits(String key, long remainingMs) {
        PlexOutcome outcome = recall(settings.getStopScene());
        if (outcome.isApplied()) {
            restoredKey = key;
            sessionEndsAtMillis = clock.millis() + remainingMs;
        }
        return outcome;
    }

    private PlexOutcome stop(String key, PlexOutcome gated) {
        boolean restored = restoredKey(key);
        // Only the session's own item ends it: another player's stop (a track, say) must not end the film's session.
        if (key.equals(playedKey) || restored) {
            playedKey = null;
            restoredKey = null;
        }
        if (gated != null) {
            return gated;
        }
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
