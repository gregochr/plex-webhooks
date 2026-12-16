package archfixtures.cycle;

import archfixtures.cycle.a.Outer;

/** Root of the cycle fixture: depends on a sub-package, which depends back on it through a nested one. */
public class Root {

    /** @return the outer */
    public Outer outer() {
        return new Outer();
    }
}
