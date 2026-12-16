package archfixtures.violators;

import java.util.concurrent.TimeUnit;
import java.util.function.LongConsumer;

/** Sleeps by call and by method reference, which the no-sleep rule must see both of. */
public class Sleeper {

    /** Sleeps through a call. @throws InterruptedException never */
    public void callSleep() throws InterruptedException {
        Thread.sleep(1);
    }

    /** Sleeps through a TimeUnit. @throws InterruptedException never */
    public void callTimeUnitSleep() throws InterruptedException {
        TimeUnit.MILLISECONDS.sleep(1);
    }

    /** @return a reference to Thread.sleep */
    public LongConsumer referenceSleep() {
        return millis -> {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
    }
}
