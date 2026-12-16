package archfixtures.cycle.a;

import archfixtures.cycle.a.b.Inner;

/** A class in a package that depends on the package nested in it. */
public class Outer {

    /** @return the inner */
    public Inner inner() {
        return new Inner();
    }
}
