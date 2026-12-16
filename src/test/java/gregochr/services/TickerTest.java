package gregochr.services;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TickerTest {

    @DisplayName("The ticker reads System.nanoTime, so two readings never go backwards and sit between the system's")
    @Test
    void readsTheMonotonicClock() {
        Ticker ticker = new Ticker();

        long before = System.nanoTime();
        long first = ticker.getAsLong();
        long second = ticker.getAsLong();
        long after = System.nanoTime();

        assertTrue(before <= first, "first reading " + first + " is before " + before);
        assertTrue(first <= second, "second reading " + second + " is before the first " + first);
        assertTrue(second <= after, "second reading " + second + " is after " + after);
    }
}
