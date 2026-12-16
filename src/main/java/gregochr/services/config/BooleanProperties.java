package gregochr.services.config;

import java.util.Locale;
import java.util.Set;

/**
 * Single boolean parser for property values, matching Spring's semantics: trimmed, case-insensitive
 * {@code true}, {@code on}, {@code yes} and {@code 1} are true; anything else (including null) is false.
 */
public final class BooleanProperties {

    private static final Set<String> TRUE_VALUES = Set.of("true", "on", "yes", "1");

    private BooleanProperties() {
    }

    /**
     * Parses a property value as a boolean.
     *
     * @param value the raw value, possibly null or padded with whitespace
     * @return true only for {@code true}, {@code on}, {@code yes} or {@code 1} in any case; false otherwise
     */
    public static boolean parse(String value) {
        return value != null && TRUE_VALUES.contains(value.trim().toLowerCase(Locale.ROOT));
    }
}
