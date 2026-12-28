package java.util;

/** {@link Collections#reverseOrder} of a {@link NullsEqual}: turning it back keeps two nulls equal again. */
interface TurnedNulls<T> extends Comparator<T> {
    @Override
    default Comparator<T> reversed() {
        return (NullsEqual<T>) (a, b) -> compare(b, a);
    }
}
