package gregochr.architecture;

import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING;

import org.junit.jupiter.api.Test;

/**
 * The general coding rules home-control applies to every module: no standard streams (log instead), no bare
 * {@code Exception}, {@code RuntimeException} or {@code Throwable} thrown, no {@code java.util.logging}, and no field
 * injection (a dependency is a constructor parameter).
 */
class CodingRulesArchitectureTest {

    @Test
    void noClassAccessesTheStandardStreams() {
        NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS.check(Imports.main());
    }

    @Test
    void noClassThrowsAGenericException() {
        NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS.check(Imports.main());
    }

    @Test
    void noClassUsesJavaUtilLogging() {
        NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING.check(Imports.main());
    }

    @Test
    void noClassUsesFieldInjection() {
        NO_CLASSES_SHOULD_USE_FIELD_INJECTION.check(Imports.main());
    }
}
