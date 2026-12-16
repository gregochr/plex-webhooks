package gregochr.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * The two class sets the architecture rules look at, each imported once for the whole test run: the application's own
 * classes (tests left out) and its test classes.
 */
final class Imports {

    /** The application's root package. */
    static final String BASE = "gregochr";

    private static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);
    private static final JavaClasses TESTS = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
            .importPackages(BASE);

    private Imports() {
    }

    /**
     * The classes under {@code src/main}.
     *
     * @return the classes
     */
    static JavaClasses main() {
        return MAIN;
    }

    /**
     * The classes under {@code src/test}.
     *
     * @return the classes
     */
    static JavaClasses tests() {
        return TESTS;
    }
}
