package gregochr.lights;

import gregochr.commands.PlexEvent;
import gregochr.commands.PlexOutcome;
import gregochr.homecontrol.HueResult;
import gregochr.support.LogCapture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("PlaybackLights: play, pause, resume and the snapshot")
public class PlaybackLightsTest extends PlaybackLightsTestBase {

    @DisplayName("The first play of a film snapshots the room, then recalls the start scene over ten seconds")
    @Test
    public void firstPlaySnapshotsThenDims() {
        PlexOutcome outcome = lights.handle(PlexEvent.PLAY, FILM);

        assertEquals(PlexOutcome.applied(START), outcome);
        InOrder order = Mockito.inOrder(hue);
        order.verify(hue).activeScene(GROUP);
        order.verify(hue).snapshot(GROUP);
        order.verify(hue).recallScene(START, FADE_MS);
        expectNothingElse();
    }

    @DisplayName("A play while the start scene is already active takes no snapshot but still recalls the scene")
    @Test
    public void startSceneAlreadyActive() {
        when(hue.activeScene(GROUP)).thenReturn(Optional.of(START));

        PlexOutcome outcome = lights.handle(PlexEvent.PLAY, FILM);

        assertEquals(PlexOutcome.applied(START), outcome);
        verify(hue).activeScene(GROUP);
        verify(hue).recallScene(START, FADE_MS);
        expectNothingElse();
    }

    @DisplayName("A play while another scene is active snapshots")
    @Test
    public void otherSceneActive() {
        when(hue.activeScene(GROUP)).thenReturn(Optional.of(STOP));

        lights.handle(PlexEvent.PLAY, FILM);

        verify(hue).snapshot(GROUP);
    }

    @DisplayName("A play whose state cannot be read takes no snapshot (the room may already be dim) and says so")
    @Test
    public void stateUnreadable() {
        when(hue.activeScene(GROUP)).thenReturn(Optional.empty());

        try (LogCapture log = new LogCapture(PlaybackLights.class)) {
            lights.handle(PlexEvent.PLAY, FILM);

            assertTrue(log.warnings().get(0).contains("could not be read"));
        }

        verify(hue).activeScene(GROUP);
        verify(hue).recallScene(START, FADE_MS);
        expectNothingElse();
    }

    @DisplayName("A repeated play of the same item in a session snapshots once and recalls the start scene again")
    @Test
    public void repeatedPlayDoesNotSnapshotTwice() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.PLAY, FILM);

        verify(hue, Mockito.times(1)).snapshot(GROUP);
        verify(hue, Mockito.times(2)).recallScene(START, FADE_MS);
    }

    @DisplayName("A play after a pause (the stop scene is lit) does not replace the film's snapshot")
    @Test
    public void playAfterPauseKeepsTheSnapshot() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.PAUSE, FILM);
        when(hue.activeScene(GROUP)).thenReturn(Optional.of(STOP));

        lights.handle(PlexEvent.PLAY, FILM);

        verify(hue, Mockito.times(1)).snapshot(GROUP);
    }

    @DisplayName("A play of a different item starts a new session and snapshots again")
    @Test
    public void differentItemSnapshotsAgain() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.PLAY, OTHER);

        verify(hue, Mockito.times(2)).snapshot(GROUP);
    }

    @DisplayName("A play of a different item clears the restored item, so its credits restore again")
    @Test
    public void differentItemClearsRestored() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        lights.handle(PlexEvent.PLAY, OTHER);

        PlexOutcome outcome = lights.handle(PlexEvent.SCROBBLE, new Playback("48990", CREDITS_MS, LENGTH_MS));

        assertEquals(PlexOutcome.restored(), outcome);
        verify(hue, Mockito.times(2)).restore(GROUP, CREDITS_MS, LENGTH_MS);
    }

    @DisplayName("A rewatch after media.stop snapshots and restores again")
    @Test
    public void rewatchAfterStop() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        lights.handle(PlexEvent.STOP, FILM);
        clock.advance(Duration.ofMillis(CREDITS_MS));

        lights.handle(PlexEvent.PLAY, FILM);
        PlexOutcome outcome = lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);

        assertEquals(PlexOutcome.restored(), outcome);
        verify(hue, Mockito.times(2)).snapshot(GROUP);
        verify(hue, Mockito.times(2)).restore(GROUP, CREDITS_MS, LENGTH_MS);
    }

    @DisplayName("No snapshot for a film that starts one millisecond before CineLight's own restore (and margin) ended")
    @Test
    public void noSnapshotWhileOwnRestoreFades() {
        filmEndsWithRestoreFading();
        clock.advance(Duration.ofMillis(LENGTH_MS - CREDITS_MS + PlaybackLights.FADE_END_MARGIN_MS - 1));

        PlexOutcome outcome = lights.handle(PlexEvent.PLAY, OTHER);

        assertEquals(PlexOutcome.applied(START), outcome);
        verify(hue, Mockito.times(1)).snapshot(GROUP);
    }

    @DisplayName("A snapshot for a film that starts exactly when CineLight's own restore and the margin have ended")
    @Test
    public void snapshotOnceTheOwnRestoreHasEnded() {
        filmEndsWithRestoreFading();
        clock.advance(Duration.ofMillis(LENGTH_MS - CREDITS_MS + PlaybackLights.FADE_END_MARGIN_MS));

        lights.handle(PlexEvent.PLAY, OTHER);

        verify(hue, Mockito.times(2)).snapshot(GROUP);
    }

    @DisplayName("A recall ends the fade-back, so the next film is snapshotted at once")
    @Test
    public void recallEndsTheFadeBack() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        lights.handle(PlexEvent.PAUSE, FILM);

        lights.handle(PlexEvent.PLAY, OTHER);

        verify(hue, Mockito.times(2)).snapshot(GROUP);
    }

    @DisplayName("A failed snapshot is logged and the start scene is still recalled")
    @Test
    public void snapshotFailureStillDims() {
        when(hue.snapshot(GROUP)).thenReturn(HueResult.failure(503, "device-offline", null));

        try (LogCapture log = new LogCapture(PlaybackLights.class)) {
            PlexOutcome outcome = lights.handle(PlexEvent.PLAY, FILM);

            assertEquals(PlexOutcome.applied(START), outcome);
            assertEquals(1, log.warnings().size());
        }
    }

    @DisplayName("A failed start-scene recall is FAILED")
    @Test
    public void recallFailure() {
        when(hue.recallScene(START, FADE_MS)).thenReturn(HueResult.unreachable());

        assertEquals(PlexOutcome.of(PlexOutcome.Kind.FAILED), lights.handle(PlexEvent.PLAY, FILM));
    }

    @DisplayName("media.resume recalls the start scene only")
    @Test
    public void resumeRecallsStart() {
        PlexOutcome outcome = lights.handle(PlexEvent.RESUME, FILM);

        assertEquals(PlexOutcome.applied(START), outcome);
        verify(hue).recallScene(START, FADE_MS);
        expectNothingElse();
    }

    @DisplayName("media.pause recalls the stop scene")
    @Test
    public void pauseRecallsStop() {
        PlexOutcome outcome = lights.handle(PlexEvent.PAUSE, FILM);

        assertEquals(PlexOutcome.applied(STOP), outcome);
        verify(hue).recallScene(STOP, FADE_MS);
        expectNothingElse();
    }

    @DisplayName("A pause before the credits recalls the stop scene and a resume then recalls the start scene")
    @Test
    public void pauseThenResumeBeforeCredits() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.PAUSE, FILM);
        PlexOutcome resumed = lights.handle(PlexEvent.RESUME, FILM);

        assertEquals(PlexOutcome.applied(START), resumed);
        InOrder order = Mockito.inOrder(hue);
        order.verify(hue).recallScene(START, FADE_MS);
        order.verify(hue).recallScene(STOP, FADE_MS);
        order.verify(hue).recallScene(START, FADE_MS);
    }
}
