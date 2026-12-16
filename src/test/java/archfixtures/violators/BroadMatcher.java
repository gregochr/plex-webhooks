package archfixtures.violators;

import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

/** Uses a broad Mockito matcher through both classes that expose it. */
public class BroadMatcher {

    /** @return the matcher result, from ArgumentMatchers */
    public String viaArgumentMatchers() {
        return ArgumentMatchers.anyString();
    }

    /** @return the matcher result, from Mockito (which extends ArgumentMatchers) */
    public Object viaMockito() {
        return Mockito.any();
    }
}
