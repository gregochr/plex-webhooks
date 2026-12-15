package archfixtures.violators;

import org.mockito.Mockito;
import org.mockito.quality.Strictness;

/** Relaxes strictness with withSettings().strictness(..). */
public class LenientBySettings {

    /** @return a lenient mock */
    public Runnable lenientMock() {
        return Mockito.mock(Runnable.class, Mockito.withSettings().strictness(Strictness.LENIENT));
    }
}
