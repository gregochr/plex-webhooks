package gregochr.services.config;

/**
 * One property as shown on the configuration page.
 *
 * @param key the property key
 * @param label a human-readable label derived from the key
 * @param value the raw value; empty for a secret
 * @param displayValue the value as displayed (number formatting applied, or Set/Not set for a secret)
 * @param type {@code boolean}, {@code number}, {@code text} or {@code secret}
 * @param duration true when the key names an interval, timeout or duration
 * @param secret true when the value is sensitive and must not be shown
 */
public record ConfigurationViewItem(
        String key,
        String label,
        String value,
        String displayValue,
        String type,
        boolean duration,
        boolean secret
) {
}
