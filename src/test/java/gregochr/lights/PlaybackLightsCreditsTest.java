package gregochr.lights;

import gregochr.commands.PlexEvent;
import gregochr.commands.PlexOutcome;
import gregochr.homecontrol.HueResult;
import gregochr.support.LogCapture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@DisplayName("PlaybackLights: credits, stop and the session")
public class PlaybackLightsCreditsTest extends PlaybackLightsTestBase {

    @DisplayName("media.scrobble restores over what is left of the film, from the payload's position and length")
    @Test
    public void scrobbleRestores() {
        lights.handle(PlexEvent.PLAY, FILM);

        PlexOutcome outcome = lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);

        assertEquals(PlexOutcome.restored(), outcome);
        verify(hue).restore(GROUP, CREDITS_MS, LENGTH_MS);
    }

    @DisplayName("A position past the length is clamped to the length")
    @Test
    public void positionPastLengthIsClamped() {
        when(hue.restore(GROUP, LENGTH_MS, LENGTH_MS)).thenReturn(OK);

        PlexOutcome outcome = lights.handle(PlexEvent.SCROBBLE, new Playback("48213", LENGTH_MS + 5, LENGTH_MS));

        assertEquals(PlexOutcome.restored(), outcome);
        verify(hue).restore(GROUP, LENGTH_MS, LENGTH_MS);
    }

    @DisplayName("A negative position is clamped to zero")
    @Test
    public void negativePositionIsClamped() {
        when(hue.restore(GROUP, 0, LENGTH_MS)).thenReturn(OK);

        lights.handle(PlexEvent.SCROBBLE, new Playback("48213", -1L, LENGTH_MS));

        verify(hue).restore(GROUP, 0, LENGTH_MS);
    }

    @DisplayName("With no snapshot the credits recall the stop scene, and the session counts as restored")
    @Test
    public void noSnapshotRecallsStopScene() {
        when(hue.restore(GROUP, CREDITS_MS, LENGTH_MS)).thenReturn(HueResult.failure(409, "conflict", "no-snapshot"));

        PlexOutcome outcome = lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);

        assertEquals(PlexOutcome.applied(STOP), outcome);
        verify(hue).restore(GROUP, CREDITS_MS, LENGTH_MS);
        verify(hue).recallScene(STOP, FADE_MS);
        expectNothingElse();
        assertEquals(PlexOutcome.Kind.IGNORED_NO_CHANGE, lights.handle(PlexEvent.RESUME, FILM).kind());
    }

    @DisplayName("Any other restore failure is FAILED, recalls nothing, and leaves the stop to recall the stop scene")
    @Test
    public void otherRestoreFailure() {
        when(hue.restore(GROUP, CREDITS_MS, LENGTH_MS)).thenReturn(HueResult.failure(503, "device-offline", null));

        assertEquals(PlexOutcome.of(PlexOutcome.Kind.FAILED), lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS));
        verify(hue).restore(GROUP, CREDITS_MS, LENGTH_MS);
        expectNothingElse();

        assertEquals(PlexOutcome.applied(STOP), lights.handle(PlexEvent.STOP, FILM));
    }

    @DisplayName("A conflict that is not no-snapshot is an ordinary failure")
    @Test
    public void otherConflictIsFailure() {
        when(hue.restore(GROUP, CREDITS_MS, LENGTH_MS)).thenReturn(HueResult.failure(409, "conflict", "other"));

        assertEquals(PlexOutcome.Kind.FAILED, lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS).kind());
    }

    @DisplayName("A credits event with no position or length recalls the stop scene instead of guessing a fade")
    @Test
    public void creditsWithoutPositionOrLength() {
        try (LogCapture log = new LogCapture(PlaybackLights.class)) {
            assertEquals(PlexOutcome.applied(STOP),
                    lights.handle(PlexEvent.SCROBBLE, new Playback("48213", null, LENGTH_MS)));
            assertEquals(1, log.warnings().size());
        }
        verify(hue).recallScene(STOP, FADE_MS);
        verifyNoMoreInteractions(hue);
    }

    @DisplayName("A credits event with a zero length recalls the stop scene")
    @Test
    public void creditsWithZeroLength() {
        assertEquals(PlexOutcome.applied(STOP), lights.handle(PlexEvent.SCROBBLE, new Playback("48213", 5L, 0)));
    }

    @DisplayName("After the restore, a pause still recalls the stop scene (cancelling the fade-back)")
    @Test
    public void pauseAfterRestoreRecallsStop() {
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);

        PlexOutcome outcome = lights.handle(PlexEvent.PAUSE, FILM);

        assertEquals(PlexOutcome.applied(STOP), outcome);
        verify(hue).recallScene(STOP, FADE_MS);
    }

    @DisplayName("Scrobble, pause, resume, stop: nothing is recalled after the pause")
    @Test
    public void nothingAfterThePauseDuringCredits() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        lights.handle(PlexEvent.PAUSE, FILM);

        assertEquals(PlexOutcome.Kind.IGNORED_NO_CHANGE, lights.handle(PlexEvent.RESUME, FILM).kind());
        assertEquals(PlexOutcome.Kind.IGNORED_NO_CHANGE, lights.handle(PlexEvent.STOP, FILM).kind());

        verify(hue, Mockito.times(1)).recallScene(STOP, FADE_MS);
        verify(hue, Mockito.times(1)).recallScene(START, FADE_MS);
    }

    @DisplayName("Scrobble then stop leaves the restore running: the stop does nothing")
    @Test
    public void stopDuringCreditsDoesNothing() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);

        assertEquals(PlexOutcome.Kind.IGNORED_NO_CHANGE, lights.handle(PlexEvent.STOP, FILM).kind());

        verify(hue, Mockito.never()).recallScene(STOP, FADE_MS);
    }

    @DisplayName("A repeated play and a repeated scrobble of the restored item do nothing")
    @Test
    public void repeatsAfterRestoreDoNothing() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);

        assertEquals(PlexOutcome.Kind.IGNORED_NO_CHANGE, lights.handle(PlexEvent.PLAY, FILM).kind());
        assertEquals(PlexOutcome.Kind.IGNORED_NO_CHANGE, lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS).kind());

        verify(hue, Mockito.times(1)).restore(GROUP, CREDITS_MS, LENGTH_MS);
        verify(hue, Mockito.times(1)).recallScene(START, FADE_MS);
    }

    @DisplayName("media.stop without a restore recalls the stop scene")
    @Test
    public void stopRecallsStop() {
        lights.handle(PlexEvent.PLAY, FILM);

        assertEquals(PlexOutcome.applied(STOP), lights.handle(PlexEvent.STOP, FILM));
    }

    @DisplayName("Stop ends the session even when it does nothing: the same item plays afresh afterwards")
    @Test
    public void stopEndsTheSession() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        lights.handle(PlexEvent.STOP, FILM);
        clock.advance(Duration.ofMillis(LENGTH_MS));

        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.PLAY, FILM));
        verify(hue, Mockito.times(2)).snapshot(GROUP);
    }

    @DisplayName("Events with no ratingKey form one anonymous session")
    @Test
    public void noRatingKey() {
        Playback anonymous = Playback.unknown();

        lights.handle(PlexEvent.PLAY, anonymous);
        lights.handle(PlexEvent.PLAY, new Playback("  ", null, 0));

        verify(hue, Mockito.times(1)).snapshot(GROUP);
        assertTrue(lights.handle(PlexEvent.STOP, anonymous).isApplied());
    }

    @DisplayName("The scenes and the group are read afresh for every event, so a hot reload takes effect")
    @Test
    public void settingsAreReadPerEvent() {
        LightingSettings settings = new LightingSettings(GROUP, START, STOP);
        PlaybackLights reloaded = new PlaybackLights(hue, settings, clock);
        settings.onPropertiesUpdated(new gregochr.services.config.PropertiesUpdatedEvent(this,
                java.util.Map.of("hue.stop-scene", "lounge_dim")));
        when(hue.recallScene("lounge_dim", FADE_MS)).thenReturn(OK);

        assertEquals(PlexOutcome.applied("lounge_dim"), reloaded.handle(PlexEvent.PAUSE, FILM));
    }

    @DisplayName("A stop whose rule is off still ends the session, so the rewatch is snapshotted and dimmed")
    @Test
    public void gatedStopStillEndsTheSession() {
        PlexOutcome ruleOff = PlexOutcome.of(PlexOutcome.Kind.IGNORED_RULE_OFF);
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);

        assertEquals(ruleOff, lights.stop(FILM, ruleOff));
        verify(hue, Mockito.never()).recallScene(STOP, FADE_MS);
        // The fade has not ended: only the stop's bookkeeping can make this play start a session afresh.
        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.PLAY, FILM));
        verify(hue, Mockito.times(1)).snapshot(GROUP);
    }

    @DisplayName("A gated stop of an item that was not restored recalls nothing but clears the session")
    @Test
    public void gatedStopOfAnUnrestoredItem() {
        PlexOutcome skipped = PlexOutcome.of(PlexOutcome.Kind.IGNORED_SKIP_FLAG);
        lights.handle(PlexEvent.PLAY, FILM);

        assertEquals(skipped, lights.stop(FILM, skipped));
        lights.handle(PlexEvent.PLAY, FILM);

        verify(hue, Mockito.times(2)).snapshot(GROUP);
        verify(hue, Mockito.never()).recallScene(STOP, FADE_MS);
    }

    @DisplayName("A stop that reaches the lights recalls the stop scene through stop() too")
    @Test
    public void ungatedStopRecalls() {
        lights.handle(PlexEvent.PLAY, FILM);

        assertEquals(PlexOutcome.applied(STOP), lights.stop(FILM, null));
    }

    @DisplayName("A lost stop: the film is played again once its fade has ended, and starts a new session")
    @Test
    public void lostStopThenReplayNextDay() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        clock.advance(Duration.ofHours(24));

        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.PLAY, FILM));

        verify(hue, Mockito.times(2)).snapshot(GROUP);
        verify(hue, Mockito.times(2)).recallScene(START, FADE_MS);
        // The new session can be restored again.
        assertEquals(PlexOutcome.restored(), lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS));
        verify(hue, Mockito.times(2)).restore(GROUP, CREDITS_MS, LENGTH_MS);
    }

    @DisplayName("A play one millisecond before the film's end plus the margin is still the film ending")
    @Test
    public void playBeforeTheFadeEnds() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        clock.advance(Duration.ofMillis(LENGTH_MS - CREDITS_MS + PlaybackLights.FADE_END_MARGIN_MS - 1));

        assertEquals(PlexOutcome.Kind.IGNORED_NO_CHANGE, lights.handle(PlexEvent.PLAY, FILM).kind());
    }

    @DisplayName("A play exactly at the film's end plus the margin starts a new session")
    @Test
    public void playWhenTheFadeEnds() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        clock.advance(Duration.ofMillis(LENGTH_MS - CREDITS_MS + PlaybackLights.FADE_END_MARGIN_MS));

        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.PLAY, FILM));
    }

    @DisplayName("A film with no ratingKey whose stop was lost also plays afresh once the fade has ended")
    @Test
    public void blankKeyReplay() {
        Playback blank = new Playback(null, CREDITS_MS, LENGTH_MS);
        lights.handle(PlexEvent.PLAY, blank);
        lights.handle(PlexEvent.SCROBBLE, blank);
        clock.advance(Duration.ofHours(24));

        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.PLAY, blank));
        verify(hue, Mockito.times(2)).snapshot(GROUP);
    }

    @DisplayName("A debug event recalls its scene and leaves the session alone")
    @Test
    public void recallOnlyStaysOutsideTheSession() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);

        assertEquals(PlexOutcome.applied(START), lights.recallOnly(PlexEvent.PLAY));
        assertEquals(PlexOutcome.applied(START), lights.recallOnly(PlexEvent.RESUME));
        assertEquals(PlexOutcome.applied(STOP), lights.recallOnly(PlexEvent.PAUSE));
        assertEquals(PlexOutcome.applied(STOP), lights.recallOnly(PlexEvent.STOP));
        assertEquals(PlexOutcome.applied(STOP), lights.recallOnly(PlexEvent.SCROBBLE));

        verify(hue, Mockito.times(1)).snapshot(GROUP);
        verify(hue, Mockito.times(1)).restore(GROUP, CREDITS_MS, LENGTH_MS);
    }

    @DisplayName("A debug recall fails as FAILED when the scene cannot be recalled")
    @Test
    public void recallOnlyFailure() {
        when(hue.recallScene(START, FADE_MS)).thenReturn(HueResult.unreachable());

        assertEquals(PlexOutcome.Kind.FAILED, lights.recallOnly(PlexEvent.PLAY).kind());
    }

    @DisplayName("A gated stop of another item (a track on another player) leaves the film's session and fade alone")
    @Test
    public void gatedStopOfAnotherItemKeepsTheSession() {
        PlexOutcome ruleOff = PlexOutcome.of(PlexOutcome.Kind.IGNORED_RULE_OFF);
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);

        assertEquals(ruleOff, lights.stop(OTHER, ruleOff));

        assertEquals(PlexOutcome.Kind.IGNORED_NO_CHANGE, lights.handle(PlexEvent.STOP, FILM).kind());
        verify(hue, Mockito.never()).recallScene(STOP, FADE_MS);
        verify(hue, Mockito.times(1)).restore(GROUP, CREDITS_MS, LENGTH_MS);
    }

    @DisplayName("A gated stop of another item, while the film plays, does not end the film's session either")
    @Test
    public void gatedStopOfAnotherItemWhilePlaying() {
        PlexOutcome ruleOff = PlexOutcome.of(PlexOutcome.Kind.IGNORED_RULE_OFF);
        lights.handle(PlexEvent.PLAY, FILM);

        lights.stop(OTHER, ruleOff);
        lights.handle(PlexEvent.PLAY, FILM);

        verify(hue, Mockito.times(1)).snapshot(GROUP);
    }

    @DisplayName("With no snapshot the credits recall the stop scene, and a play of the film during them does nothing")
    @Test
    public void playDuringCreditsAfterNoSnapshot() {
        when(hue.restore(GROUP, CREDITS_MS, LENGTH_MS)).thenReturn(HueResult.failure(409, "conflict", "no-snapshot"));
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        clock.advance(Duration.ofMillis(1_000));

        assertEquals(PlexOutcome.Kind.IGNORED_NO_CHANGE, lights.handle(PlexEvent.PLAY, FILM).kind());

        verify(hue, Mockito.times(1)).recallScene(START, FADE_MS);
        verify(hue, Mockito.times(1)).snapshot(GROUP);
    }

    @DisplayName("After the credits' stop scene (no snapshot) the session still expires with the film")
    @Test
    public void noSnapshotSessionExpiresWithTheFilm() {
        when(hue.restore(GROUP, CREDITS_MS, LENGTH_MS)).thenReturn(HueResult.failure(409, "conflict", "no-snapshot"));
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        clock.advance(Duration.ofMillis(LENGTH_MS - CREDITS_MS + PlaybackLights.FADE_END_MARGIN_MS));

        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.PLAY, FILM));
    }

    @DisplayName("A pause during the credits does not make a later play of the film a new session")
    @Test
    public void playAfterScrobbleAndPause() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        lights.handle(PlexEvent.PAUSE, FILM_CREDITS);
        clock.advance(Duration.ofMillis(1_000));

        assertEquals(PlexOutcome.Kind.IGNORED_NO_CHANGE, lights.handle(PlexEvent.PLAY, FILM).kind());

        verify(hue, Mockito.times(1)).snapshot(GROUP);
        verify(hue, Mockito.times(1)).recallScene(START, FADE_MS);
    }

    @DisplayName("A credits event with no position leaves a session that ends at once, so a later play is a new one")
    @Test
    public void creditsWithoutPositionEndImmediately() {
        Playback noPosition = new Playback("48213", null, LENGTH_MS);
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, noPosition);
        clock.advance(Duration.ofMillis(PlaybackLights.FADE_END_MARGIN_MS));

        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.PLAY, FILM));
    }

    @DisplayName("A stop during the fade ends the session, and a later play of the same item is a new one")
    @Test
    public void stopDuringTheFadeThenPlay() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        lights.handle(PlexEvent.STOP, FILM);

        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.PLAY, FILM));

        // CineLight's own restore is still fading, so the room is not snapshotted at its half-restored state.
        verify(hue, Mockito.times(1)).snapshot(GROUP);
        verify(hue, Mockito.times(2)).recallScene(START, FADE_MS);
    }

    @DisplayName("A different film that starts while the fade runs is a new session and is not snapshotted")
    @Test
    public void differentFilmDuringTheFade() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        clock.advance(Duration.ofMillis(1_000));

        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.PLAY, OTHER));

        verify(hue, Mockito.times(1)).snapshot(GROUP);
    }

    @DisplayName("A play of another item ends a restored session that no play of the item started")
    @Test
    public void playOfAnotherItemClearsAnUnplayedRestore() {
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        lights.handle(PlexEvent.PLAY, OTHER);

        assertEquals(PlexOutcome.applied(STOP), lights.handle(PlexEvent.STOP, FILM));
        verify(hue).recallScene(STOP, FADE_MS);
    }

    @DisplayName("A stop of a played item that never reached the credits ends its session, so the next play snapshots")
    @Test
    public void stopOfAPlayedItemEndsItsSession() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.STOP, FILM);
        lights.handle(PlexEvent.PLAY, FILM);

        verify(hue, Mockito.times(2)).snapshot(GROUP);
    }

    @DisplayName("A stop scene that fails after the credits leaves the item unrestored, so a resume still dims")
    @Test
    public void failedStopSceneAfterCreditsIsNotARestore() {
        when(hue.restore(GROUP, CREDITS_MS, LENGTH_MS)).thenReturn(HueResult.failure(409, "conflict", "no-snapshot"));
        when(hue.recallScene(STOP, FADE_MS)).thenReturn(HueResult.failure(503, "device-offline", null));

        assertEquals(PlexOutcome.Kind.FAILED, lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS).kind());

        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.RESUME, FILM));
    }

    @DisplayName("A successful snapshot logs no warning")
    @Test
    public void successfulSnapshotLogsNoWarning() {
        try (LogCapture log = new LogCapture(PlaybackLights.class)) {
            lights.handle(PlexEvent.PLAY, FILM);

            assertTrue(log.warnings().isEmpty());
        }
        verify(hue).snapshot(GROUP);
    }

    @DisplayName("With no restore ever fading, a play snapshots even at the start of the epoch")
    @Test
    public void noRestoreMeansNoFadeAtEpochZero() {
        clock.set(Instant.EPOCH);

        lights.handle(PlexEvent.PLAY, FILM);

        verify(hue).snapshot(GROUP);
    }

    @DisplayName("A stop of a restored item that no play started ends its session, so a resume dims again")
    @Test
    public void stopEndsAnUnplayedRestoredSession() {
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        lights.handle(PlexEvent.STOP, FILM);

        assertEquals(PlexOutcome.applied(START), lights.handle(PlexEvent.RESUME, FILM));
    }
}
