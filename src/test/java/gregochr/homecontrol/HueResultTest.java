package gregochr.homecontrol;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("HueResult")
public class HueResultTest {

    @DisplayName("Only a conflict with the no-snapshot reason is a missing snapshot")
    @Test
    public void isNoSnapshot() {
        assertTrue(HueResult.failure(409, "conflict", "no-snapshot").isNoSnapshot());
        assertFalse(HueResult.failure(409, "conflict", "other").isNoSnapshot());
        assertFalse(HueResult.failure(409, "conflict", null).isNoSnapshot());
        assertFalse(HueResult.failure(409, "stale", "no-snapshot").isNoSnapshot());
        assertFalse(HueResult.failure(409, null, "no-snapshot").isNoSnapshot());
        assertFalse(HueResult.failure(500, null, null).isNoSnapshot());
    }
}
