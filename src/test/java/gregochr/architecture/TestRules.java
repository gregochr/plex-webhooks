package gregochr.architecture;

import static com.tngtech.archunit.lang.SimpleConditionEvent.violated;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;

/**
 * The rules about the tests themselves, as home-control's {@code TestRules} (which AGENTS.md asks reviewers to look
 * for). They are meant for the test classes ({@code OnlyIncludeTests}), and every ban sees a direct call and a method
 * reference alike. Mockito is matched by class <em>name</em> only.
 */
final class TestRules {

    private static final String MOCKITO = "org.mockito.Mockito";
    private static final String MOCK_SETTINGS = "org.mockito.MockSettings";
    private static final String ARGUMENT_MATCHERS = "org.mockito.ArgumentMatchers";
    private static final String MOCK = "org.mockito.Mock";

    private TestRules() {
    }

    /**
     * Every rule of this class as one rule.
     *
     * @return the rule
     */
    static ArchRule all() {
        return CompositeArchRule.of(noSleep()).and(noParking()).and(noBroadMatchers()).and(noLenient());
    }

    /**
     * No test sleeps: {@code Thread.sleep} and {@code TimeUnit.sleep}, called or referenced. Tests advance a manual
     * scheduler or await a condition instead.
     *
     * @return the rule
     */
    static ArchRule noSleep() {
        return noClasses().should().accessTargetWhere(access("is Thread.sleep or TimeUnit.sleep",
                target -> "sleep".equals(target.getName())
                    && (target.getOwner().isAssignableTo(Thread.class)
                    || target.getOwner().isAssignableTo(TimeUnit.class))))
            .as("no test should sleep")
            .because("tests wait on latches and manual time, never on the clock");
    }

    /**
     * No test parks a thread itself ({@code LockSupport.park}, {@code parkNanos}, {@code parkUntil}).
     *
     * @return the rule
     */
    static ArchRule noParking() {
        return noClasses().should().accessTargetWhere(access("is LockSupport.park, parkNanos or parkUntil",
                target -> target.getName().startsWith("park") && target.getOwner().isAssignableTo(LockSupport.class)))
            .as("no test should park a thread")
            .because("tests wait with Awaitility on a condition, never by parking");
    }

    /**
     * No test uses a broad Mockito matcher: any method starting {@code any} on {@code ArgumentMatchers} or a type
     * that extends it, so {@code Mockito.any()} counts.
     *
     * @return the rule
     */
    static ArchRule noBroadMatchers() {
        return noClasses().should().accessTargetWhere(access("is an any matcher of Mockito",
                target -> target.getName().startsWith("any") && target.getOwner().isAssignableTo(ARGUMENT_MATCHERS)))
            .as("no test should use a broad Mockito matcher")
            .because("tests use exact arguments and verifyNoMoreInteractions; Mockito.any() is ArgumentMatchers.any()");
    }

    /**
     * No test makes a mock lenient, by any of three routes: {@code Mockito.lenient()}, a {@code @Mock} field that is
     * lenient, or {@code MockSettings.strictness(..)}. (home-control's rule also bans {@code @MockitoSettings} with a
     * lenient strictness; CineLight has no {@code mockito-junit-jupiter}, so that annotation cannot occur.)
     *
     * @return the rule
     */
    static ArchRule noLenient() {
        ArchRule call = noClasses().should().accessTargetWhere(access("is Mockito.lenient",
                target -> "lenient".equals(target.getName()) && target.getOwner().isAssignableTo(MOCKITO)))
                .as("no test should call Mockito.lenient()");
        ArchRule onAField = classes().should(haveNoLenientMockField())
                .as("no test field should be a lenient @Mock")
                .because("@Mock(strictness = LENIENT) and @Mock(lenient = true) make that mock lenient");
        ArchRule bySettings = noClasses().should().accessTargetWhere(access("is MockSettings.strictness",
                target -> "strictness".equals(target.getName()) && target.getOwner().isAssignableTo(MOCK_SETTINGS)))
                .as("no test should relax strictness with withSettings().strictness(..)")
                .because("withSettings().strictness(...) is the lenient mock call by another name");
        return CompositeArchRule.of(call).and(onAField).and(bySettings)
            .because("a mock that is not used strictly hides a test that does not test");
    }

    /**
     * Looks at the fields of every class, so a test set with no fields at all is not an empty selection (as
     * {@code noFields()} would make it).
     */
    private static ArchCondition<JavaClass> haveNoLenientMockField() {
        DescribedPredicate<JavaAnnotation<?>> lenientMock = makingMocksLenient(MOCK);
        return new ArchCondition<>("have no field that is a lenient @Mock") {
            @Override
            public void check(JavaClass type, ConditionEvents events) {
                for (JavaField field : type.getFields()) {
                    if (field.getAnnotations().stream().anyMatch(lenientMock)) {
                        events.add(violated(field, field.getDescription() + " is a lenient @Mock"));
                    }
                }
            }
        };
    }

    /** An annotation of the type that sets the strictness to LENIENT, or {@code lenient} to true. */
    private static DescribedPredicate<JavaAnnotation<?>> makingMocksLenient(String type) {
        String simpleName = type.substring(type.lastIndexOf('.') + 1);
        return DescribedPredicate.describe("@" + simpleName + " that makes mocks lenient",
            annotation -> annotation.getRawType().getName().equals(type)
                && (annotation.get("strictness").map(value -> value.toString().contains("LENIENT")).orElse(false)
                    || annotation.get("lenient").map(Boolean.TRUE::equals).orElse(false)));
    }

    private static DescribedPredicate<JavaAccess<?>> access(String description, Predicate<AccessTarget> test) {
        return DescribedPredicate.describe(description, access -> test.test(access.getTarget()));
    }
}
