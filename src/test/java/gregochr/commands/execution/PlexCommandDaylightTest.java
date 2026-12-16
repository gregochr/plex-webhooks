package gregochr.commands.execution;

import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexOutcome;
import gregochr.lights.DaylightGate;
import gregochr.lights.Playback;
import gregochr.lights.PlaybackLights;
import gregochr.services.config.ConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Where the daylight gate sits among the checks of {@link PlexCommand#run}, and which events it gates. */
@DisplayName("Plex command and the daylight gate")
public class PlexCommandDaylightTest {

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

    private static final Playback FILM = new Playback("48213", 100L, 7_200_000);

    private PlexCommand movie(PlexEvent event, boolean skipLights, boolean recallOnly) {
        return new PlexCommand(event, "Heat", 1, PlexMediaType.MOVIE, FILM, skipLights, recallOnly);
    }

    private void allowEverything(PlexEvent event) {
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(event, PlexMediaType.MOVIE)).thenReturn(true);
    }

    @DisplayName("In daylight a play or resume is ignored and the lights are not touched")
    @ParameterizedTest(name = "{0} in daylight")
    @EnumSource(value = PlexEvent.class, names = {"PLAY", "RESUME"})
    public void testDaylightIgnoresPlayAndResume(PlexEvent event) {
        allowEverything(event);
        when(daylightGate.isDaylight()).thenReturn(true);

        PlexOutcome outcome = movie(event, false, false).run(playbackLights, configService, plexCommandConfig,
                daylightGate);

        assertEquals(PlexOutcome.of(PlexOutcome.Kind.IGNORED_DAYLIGHT), outcome);
        assertFalse(outcome.isApplied());
        verifyNoInteractions(playbackLights);
    }

    @DisplayName("When it is not daylight a play or resume reaches the lights")
    @ParameterizedTest(name = "{0} in the dark")
    @EnumSource(value = PlexEvent.class, names = {"PLAY", "RESUME"})
    public void testDarkLetsPlayAndResumeThrough(PlexEvent event) {
        allowEverything(event);
        when(daylightGate.isDaylight()).thenReturn(false);
        when(playbackLights.handle(event, FILM)).thenReturn(PlexOutcome.applied("start-scene"));

        assertEquals(PlexOutcome.applied("start-scene"),
                movie(event, false, false).run(playbackLights, configService, plexCommandConfig, daylightGate));
        verify(daylightGate).isDaylight();
    }

    @DisplayName("Daylight never stops a pause, the credits or a stop: a room dimmed in the dark is brought back")
    @ParameterizedTest(name = "{0} in daylight")
    @EnumSource(value = PlexEvent.class, names = {"PAUSE", "SCROBBLE"})
    public void testDaylightDoesNotGatePauseOrScrobble(PlexEvent event) {
        allowEverything(event);
        when(daylightGate.isDaylight()).thenReturn(true);
        when(playbackLights.handle(event, FILM)).thenReturn(PlexOutcome.applied("stop-scene"));

        assertEquals(PlexOutcome.applied("stop-scene"),
                movie(event, false, false).run(playbackLights, configService, plexCommandConfig, daylightGate));
        verifyNoInteractions(daylightGate);
    }

    @DisplayName("Daylight does not stop a stop, which still recalls and ends its session")
    @Test
    public void testDaylightDoesNotGateStop() {
        allowEverything(PlexEvent.STOP);
        when(daylightGate.isDaylight()).thenReturn(true);
        when(playbackLights.stop(FILM, null)).thenReturn(PlexOutcome.applied("stop-scene"));

        assertEquals(PlexOutcome.applied("stop-scene"),
                movie(PlexEvent.STOP, false, false).run(playbackLights, configService, plexCommandConfig,
                        daylightGate));
        verifyNoInteractions(daylightGate);
    }

    @DisplayName("A Debug recall is never gated by daylight, and does not even ask")
    @ParameterizedTest(name = "{0} recall in daylight")
    @EnumSource(value = PlexEvent.class, names = {"PLAY", "RESUME"})
    public void testDaylightDoesNotGateDebugRecalls(PlexEvent event) {
        allowEverything(event);
        when(daylightGate.isDaylight()).thenReturn(true);
        when(playbackLights.recallOnly(event)).thenReturn(PlexOutcome.applied("start-scene"));

        assertEquals(PlexOutcome.applied("start-scene"),
                movie(event, false, true).run(playbackLights, configService, plexCommandConfig, daylightGate));
        verifyNoInteractions(daylightGate);
    }

    @DisplayName("The skip flag is checked before daylight, so a skipped play reports the skip and never asks")
    @Test
    public void testSkipFlagComesBeforeDaylight() {
        allowEverything(PlexEvent.PLAY);
        when(daylightGate.isDaylight()).thenReturn(true);

        assertEquals(PlexOutcome.of(PlexOutcome.Kind.IGNORED_SKIP_FLAG),
                movie(PlexEvent.PLAY, true, false).run(playbackLights, configService, plexCommandConfig, daylightGate));
        verifyNoInteractions(daylightGate);
    }

    @DisplayName("A disabled rule is reported before daylight, and never asks")
    @Test
    public void testRuleOffComesBeforeDaylight() {
        when(configService.isHueIntegrationEnabled()).thenReturn(true);
        when(plexCommandConfig.isCommandEnabled(PlexEvent.PLAY, PlexMediaType.MOVIE)).thenReturn(false);
        when(daylightGate.isDaylight()).thenReturn(true);

        assertEquals(PlexOutcome.of(PlexOutcome.Kind.IGNORED_RULE_OFF),
                movie(PlexEvent.PLAY, false, false).run(playbackLights, configService, plexCommandConfig,
                        daylightGate));
        verifyNoInteractions(daylightGate);
    }

    @DisplayName("Hue disabled is reported before daylight, and never asks")
    @Test
    public void testHueDisabledComesBeforeDaylight() {
        when(configService.isHueIntegrationEnabled()).thenReturn(false);
        when(daylightGate.isDaylight()).thenReturn(true);

        assertEquals(PlexOutcome.of(PlexOutcome.Kind.IGNORED_HUE_DISABLED),
                movie(PlexEvent.PLAY, false, false).run(playbackLights, configService, plexCommandConfig,
                        daylightGate));
        verifyNoInteractions(daylightGate);
    }
}
