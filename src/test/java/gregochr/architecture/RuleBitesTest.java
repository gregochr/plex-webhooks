package gregochr.architecture;

import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every rule of this package fails on a class that breaks it, and names it. The violators are in the
 * {@code archfixtures} package, outside the application's own, so the real rules never see them. A rule that matched
 * nothing would pass on any code, so each one is shown to reject a violator and never "failed to check any classes".
 */
class RuleBitesTest {

    private static final JavaClasses VIOLATORS = new ClassFileImporter().importPackages("archfixtures.violators");
    private static final JavaClasses CYCLE = new ClassFileImporter().importPackages("archfixtures.cycle");

    private static void rejects(ArchRule rule, String... offenders) {
        AssertionError error = assertThrows(AssertionError.class, () -> rule.check(VIOLATORS));
        String message = error.getMessage();
        assertTrue(message.contains("was violated"), message);
        for (String offender : offenders) {
            assertTrue(message.contains(offender), "expected " + offender + " in: " + message);
        }
    }

    @DisplayName("the slices put the root and every nested package on their own, so a cycle through the root shows")
    @Test
    void theCycleRuleSeesACycleThroughTheRootPackage() {
        AssertionError error = assertThrows(AssertionError.class,
                () -> slices().assignedFrom(PackageSlices.of("archfixtures.cycle")).should().beFreeOfCycles()
                .check(CYCLE));
        String message = error.getMessage();
        assertTrue(message.contains("Cycle detected"), message);
        assertTrue(message.contains("Slice " + PackageSlices.ROOT), message);
        assertTrue(message.contains("Slice a.b"), message);
    }

    @Test
    void noSleepRejectsThreadAndTimeUnitSleep() {
        rejects(TestRules.noSleep(), "Sleeper.callSleep", "Sleeper.callTimeUnitSleep", "Sleeper.referenceSleep");
    }

    @Test
    void noParkingRejectsParkNanos() {
        rejects(TestRules.noParking(), "Parker.park");
    }

    @Test
    void noBroadMatchersRejectsAnyOnArgumentMatchersAndOnMockito() {
        rejects(TestRules.noBroadMatchers(), "BroadMatcher.viaArgumentMatchers", "BroadMatcher.viaMockito");
    }

    @Test
    void noLenientRejectsEachRoute() {
        rejects(TestRules.noLenient(), "LenientCall.lenientStub", "LenientField.lenientMock",
                "LenientField.alsoLenient", "LenientBySettings.lenientMock");
    }

    @Test
    void allCombinesTheFourRules() {
        rejects(TestRules.all(), "Sleeper", "Parker", "BroadMatcher", "LenientCall");
    }

    @Test
    void noWallClockNowRejectsNowOnJavaTimeClasses() {
        rejects(WallClockRules.noWallClockNow(), "ClockReaders.instantNow", "ClockReaders.localDateNow");
    }

    @Test
    void noWallClockNowAllowsTheFormThatIsHandedTheClock() {
        AssertionError error = assertThrows(AssertionError.class,
                () -> WallClockRules.noWallClockNow().check(VIOLATORS));
        assertFalse(error.getMessage().contains("ClockReaders.timeFrom"), error.getMessage());
    }

    @Test
    void noDirectSystemTimeRejectsBothReadings() {
        rejects(WallClockRules.noDirectSystemTime("archfixtures.violators.TickerLike"), "ClockReaders.currentMillis",
                "ClockReaders.nanos");
    }

    @Test
    void theTickerMayReadTheMonotonicClockAndNoOneElseMay() {
        AssertionError error = assertThrows(AssertionError.class,
                () -> WallClockRules.noDirectSystemTime("archfixtures.violators.TickerLike").check(VIOLATORS));
        assertFalse(error.getMessage().contains("TickerLike"), error.getMessage());
    }

    @Test
    void noIntervalBetweenReadingsRejectsBetweenAndUntil() {
        rejects(WallClockRules.noIntervalBetweenReadings(), "ClockReaders.durationBetween",
                "ClockReaders.unitBetween", "ClockReaders.until");
    }
}
