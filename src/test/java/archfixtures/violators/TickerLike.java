package archfixtures.violators;

/** Stands for the one monotonic source, which is allowed to read System.nanoTime(). */
public class TickerLike {

    /** @return the monotonic reading */
    public long nanos() {
        return System.nanoTime();
    }
}
