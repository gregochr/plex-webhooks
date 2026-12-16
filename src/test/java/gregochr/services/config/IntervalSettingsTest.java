package gregochr.services.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IntervalSettingsTest {

    @DisplayName("parseIntervalMs returns the value in range and null outside it")
    @Test
    void testParseIntervalMs() {
        assertEquals(1000L, IntervalSettings.parseIntervalMs("1000"));
        assertEquals(86_400_000L, IntervalSettings.parseIntervalMs("86400000"));
        assertNull(IntervalSettings.parseIntervalMs("999"));
        assertNull(IntervalSettings.parseIntervalMs("86400001"));
        assertNull(IntervalSettings.parseIntervalMs(null));
    }
}
