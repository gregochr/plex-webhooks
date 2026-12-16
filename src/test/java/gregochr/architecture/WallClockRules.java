package gregochr.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.AccessTarget.CodeUnitAccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.lang.ArchRule;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalUnit;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Keeps the time on the one injected {@code Clock} ({@code ClockConfig}), as home-control's wall-clock rules do (its
 * ADR-0026 and H3). The time comes from that bean, so a test can replace it, and nothing reads the clock behind it:
 * no {@code now()} on a {@code java.time} class unless it is handed that {@code Clock}, no
 * {@code System.currentTimeMillis()} or {@code System.nanoTime()},
 * and no length of time measured from two readings. Every ban sees a direct call and a method reference alike.
 *
 * <p>home-control also keeps an owner list and a monotonic {@code Ticker}; CineLight has neither, because the
 * {@code Clock} is injected where the time is needed and no class measures elapsed time against the wall clock. The
 * rules below fail on the first class that starts to ({@link WallClockArchitectureTest} applies them).
 */
final class WallClockRules {

    private static final Set<String> NATIVE_TIME = Set.of("nanoTime", "currentTimeMillis");

    private WallClockRules() {
    }

    /**
     * Bans {@code now()} on any {@code java.time} class, except the form that is handed the injected {@code Clock}
     * ({@code LocalTime.now(clock)}), which is how the time is meant to be read.
     *
     * @return the rule
     */
    static ArchRule noWallClockNow() {
        return noClasses().should().accessTargetWhere(access("is now() on a java.time class, not given the Clock",
                target -> "now".equals(target.getName()) && "java.time".equals(target.getOwner().getPackageName())
                    && !takesTheClock(target)))
            .as("no class should read now() from a java.time class without the injected Clock")
            .because("the time comes from the injected Clock");
    }

    /**
     * Bans reading {@code System.nanoTime()} and {@code System.currentTimeMillis()} directly, in every class except
     * the one monotonic source.
     *
     * @param tickerClass the fully qualified name of the monotonic source, which may read {@code System.nanoTime()}
     * @return the rule
     */
    static ArchRule noDirectSystemTime(String tickerClass) {
        return noClasses().that().doNotHaveFullyQualifiedName(tickerClass).should().accessTargetWhere(access(
                "is System.nanoTime or System.currentTimeMillis",
                target -> NATIVE_TIME.contains(target.getName()) && target.getOwner().isEquivalentTo(System.class)))
            .as("no class should read System.nanoTime or System.currentTimeMillis directly")
            .because("the monotonic source is the Ticker, and wall time comes from the injected Clock");
    }

    /**
     * Bans measuring a length of time from two readings: {@code Duration.between}, any {@code TemporalUnit.between}
     * and {@code until} on a {@code java.time} temporal.
     *
     * @return the rule
     */
    static ArchRule noIntervalBetweenReadings() {
        return noClasses().should().accessTargetWhere(access(
                "is Duration.between, TemporalUnit.between or until",
                target -> "between".equals(target.getName())
                    && (target.getOwner().isAssignableTo(Duration.class)
                    || target.getOwner().isAssignableTo(TemporalUnit.class))
                    || "until".equals(target.getName()) && target.getOwner().isAssignableTo(Temporal.class)))
            .as("no class should measure a length of time from two readings")
            .because("two wall-clock readings jump with the clock");
    }

    private static boolean takesTheClock(AccessTarget target) {
        if (!(target instanceof CodeUnitAccessTarget codeUnit)) {
            return false;
        }
        return codeUnit.getRawParameterTypes().stream().anyMatch(type -> type.isEquivalentTo(Clock.class));
    }

    private static DescribedPredicate<JavaAccess<?>> access(String description, Predicate<AccessTarget> test) {
        return DescribedPredicate.describe(description, access -> test.test(access.getTarget()));
    }
}
