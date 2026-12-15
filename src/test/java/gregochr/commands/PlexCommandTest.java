package gregochr.commands;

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

    @BeforeEach
    public void setUp() {
        playbackLights = mock(PlaybackLights.class);
        configService = mock(ConfigService.class);
        plexCommandConfig = mock(PlexCommandConfig.class);
    }

    @DisplayName("Test Plex Play Movie Command")
    @Test
    public void testPlexPlayMovieCommand() {
        PlexCommand plexPlayCommand = new PlexCommand(PlexEvent.PLAY, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(playbackLights.handle(PlexEvent.PLAY, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("start-scene"));
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.MOVIE)).thenReturn(true);

        assertTrue(plexPlayCommand.execute(playbackLights, configService, plexCommandConfig));
        verify(playbackLights).handle(PlexEvent.PLAY, Playback.unknown());
    }

    @DisplayName("Test Plex Play TV Show Command")
    @Test
    public void testPlexPlayTVShowCommand() {
        PlexCommand plexPlayCommand = new PlexCommand(PlexEvent.PLAY, "Good Will Hunting", 123, PlexMediaType.EPISODE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.EPISODE)).thenReturn(false);

        assertFalse(plexPlayCommand.execute(playbackLights, configService, plexCommandConfig));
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

        assertTrue(plexResumeCommand.execute(playbackLights, configService, plexCommandConfig));
        verify(playbackLights).handle(PlexEvent.RESUME, Playback.unknown());
    }

    @DisplayName("Test Plex Resume TV Show Command")
    @Test
    public void testPlexResumeTVShowCommand() {
        PlexCommand plexResumeCommand =
                new PlexCommand(PlexEvent.RESUME, "Good Will Hunting", 123, PlexMediaType.EPISODE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.RESUME, PlexMediaType.EPISODE)).thenReturn(false);

        assertFalse(plexResumeCommand.execute(playbackLights, configService, plexCommandConfig));
    }

    @DisplayName("Test Plex Stop Movie Command")
    @Test
    public void testPlexStopMovieCommand() {
        PlexCommand plexStopCommand = new PlexCommand(PlexEvent.STOP, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(playbackLights.handle(PlexEvent.STOP, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("stop-scene"));
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.STOP, PlexMediaType.MOVIE)).thenReturn(true);

        assertTrue(plexStopCommand.execute(playbackLights, configService, plexCommandConfig));
        verify(playbackLights).handle(PlexEvent.STOP, Playback.unknown());
    }

    @DisplayName("Test Plex Stop TV Show Command")
    @Test
    public void testPlexStopTVShowCommand() {
        PlexCommand plexStopCommand = new PlexCommand(PlexEvent.STOP, "Good Will Hunting", 123, PlexMediaType.EPISODE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.STOP, PlexMediaType.EPISODE)).thenReturn(false);

        assertFalse(plexStopCommand.execute(playbackLights, configService, plexCommandConfig));
    }

    @DisplayName("Test Plex Pause Movie Command")
    @Test
    public void testPlexPauseMovieCommand() {
        PlexCommand plexPauseCommand = new PlexCommand(PlexEvent.PAUSE, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(playbackLights.handle(PlexEvent.PAUSE, Playback.unknown()))
                .thenReturn(PlexOutcome.applied("stop-scene"));
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PAUSE, PlexMediaType.MOVIE)).thenReturn(true);

        assertTrue(plexPauseCommand.execute(playbackLights, configService, plexCommandConfig));
        verify(playbackLights).handle(PlexEvent.PAUSE, Playback.unknown());
    }

    @DisplayName("Test Plex Pause TV Show Command")
    @Test
    public void testPlexPauseTVShowCommand() {
        PlexCommand plexPauseCommand =
                new PlexCommand(PlexEvent.PAUSE, "Good Will Hunting", 123, PlexMediaType.EPISODE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PAUSE, PlexMediaType.EPISODE)).thenReturn(false);

        assertFalse(plexPauseCommand.execute(playbackLights, configService, plexCommandConfig));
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

        assertTrue(plexScrobbleCommand.execute(playbackLights, configService, plexCommandConfig));
        verify(playbackLights).handle(PlexEvent.SCROBBLE, Playback.unknown());
    }

    @DisplayName("Test Plex Scrobble TV Show Command")
    @Test
    public void testPlexScrobbleTVShowCommand() {
        PlexCommand plexScrobbleCommand =
                new PlexCommand(PlexEvent.SCROBBLE, "Good Will Hunting", 123, PlexMediaType.EPISODE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.SCROBBLE, PlexMediaType.EPISODE)).thenReturn(false);

        assertFalse(plexScrobbleCommand.execute(playbackLights, configService, plexCommandConfig));
    }

    @DisplayName("Test Plex Play Movie Command returns false when command disabled by config")
    @Test
    public void testPlexPlayMovieCommandDisabledByConfig() {
        PlexCommand plexPlayCommand = new PlexCommand(PlexEvent.PLAY, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.MOVIE)).thenReturn(false);

        assertFalse(plexPlayCommand.execute(playbackLights, configService, plexCommandConfig));
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("Test Plex Play Movie Command skips Hue when disabled")
    @Test
    public void testPlexPlayMovieCommandSkipsHueWhenDisabled() {
        PlexCommand plexPlayCommand = new PlexCommand(PlexEvent.PLAY, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertFalse(plexPlayCommand.execute(playbackLights, configService, plexCommandConfig));
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("Test Plex Stop Movie Command skips Hue when disabled")
    @Test
    public void testPlexStopMovieCommandSkipsHueWhenDisabled() {
        PlexCommand plexStopCommand = new PlexCommand(PlexEvent.STOP, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertFalse(plexStopCommand.execute(playbackLights, configService, plexCommandConfig));
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("Test Plex Pause Movie Command skips Hue when disabled")
    @Test
    public void testPlexPauseMovieCommandSkipsHueWhenDisabled() {
        PlexCommand plexPauseCommand = new PlexCommand(PlexEvent.PAUSE, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertFalse(plexPauseCommand.execute(playbackLights, configService, plexCommandConfig));
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("Test Plex Resume Movie Command skips Hue when disabled")
    @Test
    public void testPlexResumeMovieCommandSkipsHueWhenDisabled() {
        PlexCommand plexResumeCommand =
                new PlexCommand(PlexEvent.RESUME, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertFalse(plexResumeCommand.execute(playbackLights, configService, plexCommandConfig));
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("toString describes the event, title, duration and media type")
    @Test
    public void testToString() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        assertEquals("[ Event: media.play, Title: Good Will Hunting, Duration: 123, Type: movie ]",
                command.toString());
    }

    @DisplayName("toString reports an unknown media type when there is none")
    @Test
    public void testToStringWithoutMediaType() {
        PlexCommand command = new PlexCommand("media.rate", null);

        assertEquals("[ Event: media.rate, Title: , Duration: 0, Type: unknown ]", command.toString());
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

        assertFalse(command.execute(playbackLights, configService, plexCommandConfig));
        verifyNoMoreInteractions(playbackLights, plexCommandConfig);
    }

    @DisplayName("A command with no media type is skipped without consulting the per-type config")
    @Test
    public void testNoMediaTypeSkipped() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, null);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);

        assertFalse(command.execute(playbackLights, configService, plexCommandConfig));
        verifyNoMoreInteractions(playbackLights, plexCommandConfig);
    }

    @DisplayName("When Hue integration is off, the per-type config is not consulted")
    @Test
    public void testIntegrationOffShortCircuits() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        command.execute(playbackLights, configService, plexCommandConfig);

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

        assertFalse(command.execute(playbackLights, configService, plexCommandConfig));
        verify(playbackLights).handle(PlexEvent.PLAY, Playback.unknown());
    }

    @DisplayName("Test Plex Scrobble Movie Command skips Hue when disabled")
    @Test
    public void testPlexScrobbleMovieCommandSkipsHueWhenDisabled() {
        PlexCommand plexScrobbleCommand =
                new PlexCommand(PlexEvent.SCROBBLE, "Good Will Hunting", 123, PlexMediaType.MOVIE);

        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertFalse(plexScrobbleCommand.execute(playbackLights, configService, plexCommandConfig));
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
                command.run(playbackLights, configService, plexCommandConfig));
    }

    @DisplayName("run reports FAILED, with no scene id, when the bridge does not activate the scene")
    @Test
    public void testRunFailed() {
        PlexCommand command = new PlexCommand(PlexEvent.STOP, "Heat", 1, PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.STOP, PlexMediaType.MOVIE)).thenReturn(true);
        when(playbackLights.handle(PlexEvent.STOP, Playback.unknown()))
                .thenReturn(PlexOutcome.of(PlexOutcome.Kind.FAILED));

        assertEquals(PlexOutcome.of(PlexOutcome.Kind.FAILED),
                command.run(playbackLights, configService, plexCommandConfig));
    }

    @DisplayName("run reports IGNORED_RULE_OFF when the rule for the event and type is off")
    @Test
    public void testRunRuleOff() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, PlexMediaType.EPISODE);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.EPISODE)).thenReturn(false);

        assertEquals(PlexOutcome.Kind.IGNORED_RULE_OFF,
                command.run(playbackLights, configService, plexCommandConfig).kind());
        verifyNoMoreInteractions(playbackLights);
    }

    @DisplayName("run reports IGNORED_HUE_DISABLED when Hue integration is off")
    @Test
    public void testRunHueDisabled() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertEquals(PlexOutcome.Kind.IGNORED_HUE_DISABLED,
                command.run(playbackLights, configService, plexCommandConfig).kind());
    }

    @DisplayName("run reports IGNORED_UNKNOWN_TYPE, not rule off, for a recognised event with no media type")
    @Test
    public void testRunUnknownType() {
        PlexCommand command = new PlexCommand(PlexEvent.PLAY, "Heat", 1, null);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);

        assertEquals(PlexOutcome.Kind.IGNORED_UNKNOWN_TYPE,
                command.run(playbackLights, configService, plexCommandConfig).kind());
        verifyNoMoreInteractions(playbackLights, plexCommandConfig);
    }

    @DisplayName("run reports IGNORED_UNSUPPORTED for an unrecognised event")
    @Test
    public void testRunUnsupported() {
        PlexCommand command = new PlexCommand("media.rate", PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(true);

        assertEquals(PlexOutcome.Kind.IGNORED_UNSUPPORTED,
                command.run(playbackLights, configService, plexCommandConfig).kind());
    }

    @DisplayName("An unrecognised event is reported unsupported even when Hue integration is off")
    @Test
    public void testRunUnsupportedWinsOverHueDisabled() {
        PlexCommand command = new PlexCommand("media.rate", PlexMediaType.MOVIE);
        when(configService.isHueIntegrationEnabled()).thenReturn(false);

        assertEquals(PlexOutcome.Kind.IGNORED_UNSUPPORTED,
                command.run(playbackLights, configService, plexCommandConfig).kind());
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
