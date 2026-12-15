package archfixtures.cycle.a.b;

import archfixtures.cycle.Root;

/** A class in a nested package that depends on the root package, closing the cycle. */
public class Inner {

    /** @return the root */
    public Root root() {
        return new Root();
    }
}
