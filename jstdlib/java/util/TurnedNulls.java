package java.util;

import java.io.Serializable;

/** {@link Collections#reverseOrder} of a {@link NullsEqual}: turning it back keeps two nulls equal again. */
interface TurnedNulls<T> extends Comparator<T>, Serializable {
    @Override
    default Comparator<T> reversed() {
        return (NullsEqual<T>) (a, b) -> compare(b, a);
    }
}
