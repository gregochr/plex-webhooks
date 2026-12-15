package gregochr.lights;

import gregochr.commands.PlexEvent;
import gregochr.homecontrol.HomeControlHue;
import gregochr.homecontrol.HueResult;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;

import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * The fixture the PlaybackLights tests share: lights over a mocked hue-service client and a manual clock.
 */
abstract class PlaybackLightsTestBase {

    static final String GROUP = "rooms/lounge";

    static final String START = "lounge_film";

    static final String STOP = "lounge_bright";

    static final int FADE_MS = 10_000;

    static final long LENGTH_MS = 7_200_000;

    static final long CREDITS_MS = 6_624_000;

    static final Playback FILM = new Playback("48213", 0L, LENGTH_MS);

    static final Playback FILM_CREDITS = new Playback("48213", CREDITS_MS, LENGTH_MS);

    static final Playback OTHER = new Playback("48990", 0L, LENGTH_MS);

    static final HueResult OK = HueResult.success(200);

    HomeControlHue hue;

    MutableClock clock;

    PlaybackLights lights;

    @BeforeEach
    public void setUp() {
        hue = mock(HomeControlHue.class);
        clock = new MutableClock();
        lights = new PlaybackLights(hue, new LightingSettings(GROUP, START, STOP), clock);
        when(hue.activeScene(GROUP)).thenReturn(Optional.of(""));
        when(hue.snapshot(GROUP)).thenReturn(OK);
        when(hue.recallScene(START, FADE_MS)).thenReturn(OK);
        when(hue.recallScene(STOP, FADE_MS)).thenReturn(OK);
        when(hue.restore(GROUP, CREDITS_MS, LENGTH_MS)).thenReturn(OK);
    }

    void expectNothingElse() {
        verifyNoMoreInteractions(hue);
    }

    void filmEndsWithRestoreFading() {
        lights.handle(PlexEvent.PLAY, FILM);
        lights.handle(PlexEvent.SCROBBLE, FILM_CREDITS);
        lights.handle(PlexEvent.STOP, FILM);
    }
}
