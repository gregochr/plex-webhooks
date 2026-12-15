package archfixtures.violators;

import java.util.concurrent.locks.LockSupport;

/** Parks a thread. */
public class Parker {

    /** Parks for a nanosecond. */
    public void park() {
        LockSupport.parkNanos(1);
    }
}
