package archfixtures.violators;

import org.mockito.Mockito;

/** Calls Mockito.lenient(). */
public class LenientCall {

    /** @return a lenient stubbing */
    public Object lenientStub() {
        return Mockito.lenient();
    }
}
