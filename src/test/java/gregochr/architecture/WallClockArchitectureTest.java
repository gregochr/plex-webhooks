package gregochr.architecture;

import org.junit.jupiter.api.Test;

/** Applies {@link WallClockRules} to the application: the time comes from the injected {@code Clock} only. */
class WallClockArchitectureTest {

    private static final String TICKER = "gregochr.services.Ticker";

    @Test
    void noClassReadsNowFromAJavaTimeClass() {
        WallClockRules.noWallClockNow().check(Imports.main());
    }

    @Test
    void noClassReadsTheSystemTimeDirectly() {
        WallClockRules.noDirectSystemTime(TICKER).check(Imports.main());
    }

    @Test
    void noClassMeasuresALengthOfTimeFromTwoReadings() {
        WallClockRules.noIntervalBetweenReadings().check(Imports.main());
    }
}
