package gregochr.services.config;

import java.util.regex.Pattern;

/**
 * The rule for an interval setting such as {@code sse.heartbeat-interval}: a whole number of milliseconds within
 * fixed bounds.
 */
public final class IntervalSettings {

    public static final long MIN_INTERVAL_MS = 1_000L;
    public static final long MAX_INTERVAL_MS = 86_400_000L;
    private static final Pattern INTERVAL_PATTERN = Pattern.compile("\\d{1,18}");

    private IntervalSettings() {
    }

    /**
     * Parses an interval in milliseconds, returning null if it is not a whole number in the allowed range.
     */
    public static Long parseIntervalMs(String value) {
        if (value == null || !INTERVAL_PATTERN.matcher(value).matches()) {
            return null;
        }
        long ms = Long.parseLong(value);
        return ms >= MIN_INTERVAL_MS && ms <= MAX_INTERVAL_MS ? ms : null;
    }
}
