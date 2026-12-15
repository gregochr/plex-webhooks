package archfixtures.violators;

import org.mockito.Mock;

/** Has a lenient mock field. */
public class LenientField {

    @Mock(strictness = Mock.Strictness.LENIENT)
    Runnable lenientMock;

    @Mock(lenient = true)
    Runnable alsoLenient;
}
