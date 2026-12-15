package gregochr.services;

import java.util.function.LongSupplier;

/**
 * The one monotonic time source: nanoseconds from {@link System#nanoTime()}, which only moves forward and so measures
 * how long something took or when a budget runs out, where the wall {@code Clock} can jump (an NTP step, a manual
 * change). The architecture rules ban {@code System.nanoTime()} and {@code System.currentTimeMillis()} everywhere
 * else, so a class that needs elapsed time takes a {@code Ticker} (or any {@link LongSupplier}) and a test hands it a
 * manual one.
 */
public final class Ticker implements LongSupplier {

    /** Reads the monotonic clock. */
    @Override
    public long getAsLong() {
        return System.nanoTime();
    }
}
