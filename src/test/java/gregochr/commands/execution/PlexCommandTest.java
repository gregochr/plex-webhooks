package gregochr.commands.execution;

import gregochr.lights.DaylightGate;
import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexOutcome;
import gregochr.lights.Playback;
import gregochr.lights.PlaybackLights;
import gregochr.services.config.ConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

public class PlexCommandTest {

    private PlaybackLights playbackLights;
    private ConfigService configService;
    private PlexCommandConfig plexCommandConfig;
    private DaylightGate daylightGate;

    @BeforeEach
    public void setUp() {
        playbackLights = mock(PlaybackLights.class);
        configService = mock(ConfigService.class);
        plexCommandConfig = mock(PlexCommandConfig.class);
        daylightGate = mock(DaylightGate.class);
    }

    @DisplayName("Test Plex Play Movie Command")
    @Test
    public void testPlexPlayMovieCommand() {
        PlexCommand plexPlayCommand = new PlexCommand(PlexEvent.PLAY, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(playbackLights.handle(PlexEvent.PLAY, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("start-scene"));
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.MOVIE)).thenReturn(true);

        assertTrue(plexPlayCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).handle(PlexEvent.PLAY, Playback.unknown());
    }

    @DisplayName("Test Plex Play TV Show Command")
    @Test
    public void testPlexPlayTVShowCommand() {
        PlexCommand plexPlayCommand = new PlexCommand(PlexEvent.PLAY, "Good Will Hunting", 123, PlexMediaType.EPISODE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.EPISODE)).thenReturn(false);

        assertFalse(plexPlayCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
    }

    @DisplayName("Test Plex Resume Movie Command")
    @Test
    public void testPlexResumeMovieCommand() {
        PlexCommand plexResumeCommand =
                new PlexCommand(PlexEvent.RESUME, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(playbackLights.handle(PlexEvent.RESUME, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("start-scene"));
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.RESUME, PlexMediaType.MOVIE)).thenReturn(true);

        assertTrue(plexResumeCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).handle(PlexEvent.RESUME, Playback.unknown());
    }

    @DisplayName("Test Plex Resume TV Show Command")
    @Test
    public void testPlexResumeTVShowCommand() {
        PlexCommand plexResumeCommand =
                new PlexCommand(PlexEvent.RESUME, "Good Will Hunting", 123, PlexMediaType.EPISODE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.RESUME, PlexMediaType.EPISODE)).thenReturn(false);

        assertFalse(plexResumeCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
    }

    @DisplayName("Test Plex Stop Movie Command")
    @Test
    public void testPlexStopMovieCommand() {
        PlexCommand plexStopCommand = new PlexCommand(PlexEvent.STOP, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(playbackLights.stop(Playback.unknown(), null))
                .thenReturn(PlexOutcome.applied("stop-scene"));
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.STOP, PlexMediaType.MOVIE)).thenReturn(true);

        assertTrue(plexStopCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).stop(Playback.unknown(), null);
    }

    @DisplayName("Test Plex Stop TV Show Command")
    @Test
    public void testPlexStopTVShowCommand() {
        PlexCommand plexStopCommand = new PlexCommand(PlexEvent.STOP, "Good Will Hunting", 123, PlexMediaType.EPISODE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.STOP, PlexMediaType.EPISODE)).thenReturn(false);
        PlexOutcome ruleOff = PlexOutcome.of(PlexOutcome.Kind.IGNORED_RULE_OFF);
        when(playbackLights.stop(Playback.unknown(), ruleOff)).thenReturn(ruleOff);

        assertFalse(plexStopCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).stop(Playback.unknown(), ruleOff);
    }

    @DisplayName("A stop whose rule is off still ends the session, and only its recall is refused")
    @Test
    public void testStopWithRuleOffEndsTheSession() {
        Playback film = new Playback("48213", 100L, 7_200_000);
        PlexCommand stop = new PlexCommand(PlexEvent.STOP, "Heat", 1, PlexMediaType.MOVIE, film, false);
        PlexOutcome ruleOff = PlexOutcome.of(PlexOutcome.Kind.IGNORED_RULE_OFF);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.STOP, PlexMediaType.MOVIE)).thenReturn(false);
        when(playbackLights.stop(film, ruleOff)).thenReturn(ruleOff);

        assertEquals(ruleOff, stop.run(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).stop(film, ruleOff);
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("A stop of a playback that skips the lights still ends the session")
    @Test
    public void testStopWithSkipFlagEndsTheSession() {
        Playback film = new Playback("48213", 100L, 7_200_000);
        PlexCommand stop = new PlexCommand(PlexEvent.STOP, "Heat", 1, PlexMediaType.MOVIE, film, true);
        PlexOutcome skipped = PlexOutcome.of(PlexOutcome.Kind.IGNORED_SKIP_FLAG);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.STOP, PlexMediaType.MOVIE)).thenReturn(true);
        when(playbackLights.stop(film, skipped)).thenReturn(skipped);

        assertEquals(skipped, stop.run(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).stop(film, skipped);
    }

    @DisplayName("A stop of an unknown media type still ends the session")
    @Test
    public void testStopWithUnknownTypeEndsTheSession() {
        PlexCommand stop = new PlexCommand(PlexEvent.STOP, "Heat", 1, null);
        PlexOutcome unknown = PlexOutcome.of(PlexOutcome.Kind.IGNORED_UNKNOWN_TYPE);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(playbackLights.stop(Playback.unknown(), unknown)).thenReturn(unknown);

        assertEquals(unknown, stop.run(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).stop(Playback.unknown(), unknown);
    }

    @DisplayName("A debug command recalls a scene outside the session, and a debug stop is not a session stop")
    @Test
    public void testRecallOnlyStaysOutsideTheSession() {
        PlexCommand play = new PlexCommand(PlexEvent.PLAY, "Debug", 0, PlexMediaType.MOVIE, Playback.unknown(),
                false, true);
        PlexCommand stop = new PlexCommand(PlexEvent.STOP, "Debug", 0, PlexMediaType.MOVIE, Playback.unknown(),
                false, true);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.MOVIE)).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.STOP, PlexMediaType.MOVIE)).thenReturn(true);
        when(playbackLights.recallOnly(PlexEvent.PLAY)).thenReturn(PlexOutcome.applied("start-scene"));
        when(playbackLights.recallOnly(PlexEvent.STOP)).thenReturn(PlexOutcome.applied("stop-scene"));

        assertEquals(PlexOutcome.applied("start-scene"),
                play.run(playbackLights, configService, plexCommandConfig, daylightGate));
        assertEquals(PlexOutcome.applied("stop-scene"),
                stop.run(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).recallOnly(PlexEvent.PLAY);
        verify(playbackLights).recallOnly(PlexEvent.STOP);
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("Test Plex Pause Movie Command")
    @Test
    public void testPlexPauseMovieCommand() {
        PlexCommand plexPauseCommand = new PlexCommand(PlexEvent.PAUSE, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(playbackLights.handle(PlexEvent.PAUSE, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("stop-scene"));
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PAUSE, PlexMediaType.MOVIE)).thenReturn(true);

        assertTrue(plexPauseCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).handle(PlexEvent.PAUSE, Playback.unknown());
    }

    @DisplayName("Test Plex Pause TV Show Command")
    @Test
    public void testPlexPauseTVShowCommand() {
        PlexCommand plexPauseCommand =
                new PlexCommand(PlexEvent.PAUSE, "Good Will Hunting", 123, PlexMediaType.EPISODE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PAUSE, PlexMediaType.EPISODE)).thenReturn(false);

        assertFalse(plexPauseCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
    }

    @DisplayName("Test Plex Scrobble Movie Command")
    @Test
    public void testPlexScrobbleMovieCommand() {
        PlexCommand plexScrobbleCommand =
                new PlexCommand(PlexEvent.SCROBBLE, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(playbackLights.handle(PlexEvent.SCROBBLE, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("stop-scene"));
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.SCROBBLE, PlexMediaType.MOVIE)).thenReturn(true);

        assertTrue(plexScrobbleCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).handle(PlexEvent.SCROBBLE, Playback.unknown());
    }

    @DisplayName("Test Plex Scrobble TV Show Command")
    @Test
    public void testPlexScrobbleTVShowCommand() {
        PlexCommand plexScrobbleCommand =
                new PlexCommand(PlexEvent.SCROBBLE, "Good Will Hunting", 123, PlexMediaType.EPISODE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.SCROBBLE, PlexMediaType.EPISODE)).thenReturn(false);

        assertFalse(plexScrobbleCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
    }

    @DisplayName("Test Plex Play Movie Command returns false when command disabled by config")
    @Test
    public void testPlexPlayMovieCommandDisabledByConfig() {
        PlexCommand plexPlayCommand = new PlexCommand(PlexEvent.PLAY, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.MOVIE)).thenReturn(false);

        assertFalse(plexPlayCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("Test Plex Play Movie Command skips Hue when disabled")
    @Test
    public void testPlexPlayMovieCommandSkipsHueWhenDisabled() {
        PlexCommand plexPlayCommand = new PlexCommand(PlexEvent.PLAY, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertFalse(plexPlayCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("Test Plex Stop Movie Command skips Hue when disabled")
    @Test
    public void testPlexStopMovieCommandSkipsHueWhenDisabled() {
        PlexCommand plexStopCommand = new PlexCommand(PlexEvent.STOP, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(false);
        PlexOutcome disabled = PlexOutcome.of(PlexOutcome.Kind.IGNORED_HUE_DISABLED);
        when(playbackLights.stop(Playback.unknown(), disabled)).thenReturn(disabled);

        assertFalse(plexStopCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).stop(Playback.unknown(), disabled);
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("Test Plex Pause Movie Command skips Hue when disabled")
    @Test
    public void testPlexPauseMovieCommandSkipsHueWhenDisabled() {
        PlexCommand plexPauseCommand = new PlexCommand(PlexEvent.PAUSE, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertFalse(plexPauseCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("Test Plex Resume Movie Command skips Hue when disabled")
    @Test
    public void testPlexResumeMovieCommandSkipsHueWhenDisabled() {
        PlexCommand plexResumeCommand =
                new PlexCommand(PlexEvent.RESUME, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertFalse(plexResumeCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("toString describes the event, duration and media type, and never the title")
    @Test
    public void testToString() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        assertEquals("[ Event: media.play, Duration: 123, Type: movie ]",
                command.toString());
    }

    @DisplayName("toString reports an unknown media type when there is none")
    @Test
    public void testToStringWithoutMediaType() {
        PlexCommand command = new PlexCommand("media.rate", null);

        assertEquals("[ Event: media.rate, Duration: 0, Type: unknown ]", command.toString());
    }

    @DisplayName("An unrecognised event has no Plex event, an empty title and zero duration")
    @Test
    public void testUnrecognisedEventAccessors() {
        PlexCommand command = new PlexCommand("media.rate", PlexMediaType.MOVIE);

        assertEquals("media.rate", command.getEvent());
        assertNull(command.getPlexEvent());
        assertEquals("", command.getTitle());
        assertEquals(0, command.getDuration());
        assertEquals(PlexMediaType.MOVIE, command.getMediaType());
    }

    @DisplayName("A recognised event exposes its Plex event, title, duration and media type")
    @Test
    public void testRecognisedEventAccessors() {
        PlexCommand command = new PlexCommand(PlexEvent.PAUSE, "Heat", 9876, PlexMediaType.EPISODE);

        assertEquals("media.pause", command.getEvent());
        assertEquals(PlexEvent.PAUSE, command.getPlexEvent());
        assertEquals("Heat", command.getTitle());
        assertEquals(9876, command.getDuration());
        assertEquals(PlexMediaType.EPISODE, command.getMediaType());
    }

    @DisplayName("An unrecognised event is ignored without consulting the per-type config")
    @Test
    public void testUnrecognisedEventIgnored() {
        PlexCommand command = new PlexCommand("media.rate", PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);

        assertFalse(command.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verifyNoMoreInteractions(playbackLights, plexCommandConfig);
    }

    @DisplayName("A command with no media type is skipped without consulting the per-type config")
    @Test
    public void testNoMediaTypeSkipped() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, null);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);

        assertFalse(command.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verifyNoMoreInteractions(playbackLights, plexCommandConfig);
    }

    @DisplayName("When Hue integration is off, the per-type config is not consulted")
    @Test
    public void testIntegrationOffShortCircuits() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        command.execute(playbackLights, configService, plexCommandConfig, daylightGate);

        verifyNoMoreInteractions(plexCommandConfig);
    }

    @DisplayName("execute returns false when the scene activation fails")
    @Test
    public void testExecuteReturnsSceneResult() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.MOVIE)).thenReturn(true);
        when(playbackLights.handle(PlexEvent.PLAY, Playback.unknown()))
                .thenReturn(PlexOutcome.of(PlexOutcome.Kind.FAILED));

        assertFalse(command.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(playbackLights).handle(PlexEvent.PLAY, Playback.unknown());
    }

    @DisplayName("Test Plex Scrobble Movie Command skips Hue when disabled")
    @Test
    public void testPlexScrobbleMovieCommandSkipsHueWhenDisabled() {
        PlexCommand plexScrobbleCommand =
                new PlexCommand(PlexEvent.SCROBBLE, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertFalse(plexScrobbleCommand.execute(playbackLights, configService, plexCommandConfig, daylightGate));
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("run reports SCENE_APPLIED with the scene id the Hue path returned")
    @Test
    public void testRunSceneApplied() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.MOVIE)).thenReturn(true);
        when(playbackLights.handle(PlexEvent.PLAY, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("start-scene"));

        assertEquals(PlexOutcome.applied("start-scene"),
                command.run(playbackLights, configService, plexCommandConfig, daylightGate));
    }

    @DisplayName("run reports FAILED, with no scene id, when the bridge does not activate the scene")
    @Test
    public void testRunFailed() {
        PlexCommand command = new PlexCommand(PlexEvent.STOP, "Heat", 1, PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.STOP, PlexMediaType.MOVIE)).thenReturn(true);
        when(playbackLights.stop(Playback.unknown(), null))
                .thenReturn(PlexOutcome.of(PlexOutcome.Kind.FAILED));

        assertEquals(PlexOutcome.of(PlexOutcome.Kind.FAILED),
                command.run(playbackLights, configService, plexCommandConfig, daylightGate));
    }

    @DisplayName("run reports IGNORED_RULE_OFF when the rule for the event and type is off")
    @Test
    public void testRunRuleOff() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, PlexMediaType.EPISODE);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.EPISODE)).thenReturn(false);

        assertEquals(PlexOutcome.Kind.IGNORED_RULE_OFF,
                command.run(playbackLights, configService, plexCommandConfig, daylightGate).kind());
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("run reports IGNORED_HUE_DISABLED when Hue integration is off")
    @Test
    public void testRunHueDisabled() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertEquals(PlexOutcome.Kind.IGNORED_HUE_DISABLED,
                command.run(playbackLights, configService, plexCommandConfig, daylightGate).kind());
    }

    @DisplayName("run reports IGNORED_UNKNOWN_TYPE, not rule off, for a recognised event with no media type")
    @Test
    public void testRunUnknownType() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, null);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);

        assertEquals(PlexOutcome.Kind.IGNORED_UNKNOWN_TYPE,
                command.run(playbackLights, configService, plexCommandConfig, daylightGate).kind());
        verifyNoMoreInteractions(playbackLights, plexCommandConfig);
    }

    @DisplayName("run reports IGNORED_UNSUPPORTED for an unrecognised event")
    @Test
    public void testRunUnsupported() {
        PlexCommand command = new PlexCommand("media.rate", PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);

        assertEquals(PlexOutcome.Kind.IGNORED_UNSUPPORTED,
                command.run(playbackLights, configService, plexCommandConfig, daylightGate).kind());
    }

    @DisplayName("An unrecognised event is reported unsupported even when Hue integration is off")
    @Test
    public void testRunUnsupportedWinsOverHueDisabled() {
        PlexCommand command = new PlexCommand("media.rate", PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertEquals(PlexOutcome.Kind.IGNORED_UNSUPPORTED,
                command.run(playbackLights, configService, plexCommandConfig, daylightGate).kind());
        verifyNoMoreInteractions(playbackLights, plexCommandConfig);
    }

    @DisplayName("PlexOutcome applied carries the scene id; any other outcome carries none and is not applied")
    @Test
    public void testOutcomeFactories() {
        assertEquals("scene-1", PlexOutcome.applied("scene-1").sceneId());
        assertTrue(PlexOutcome.applied("scene-1").isApplied());
        assertNull(PlexOutcome.of(PlexOutcome.Kind.FAILED).sceneId());
        assertFalse(PlexOutcome.of(PlexOutcome.Kind.FAILED).isApplied());
    }
}
