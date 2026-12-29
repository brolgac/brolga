package java.util;

import java.io.Serializable;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;

/** A comparator that keeps two nulls equal, whatever is added to it. */
interface NullsEqual<T> extends Comparator<T>, Serializable {
    /** What {@link Collections#reverseOrder} makes of this: an addition to it is asked about two nulls. */
    default Comparator<T> turned() {
        return (TurnedNulls<T>) (a, b) -> compare(b, a);
    }

    @Override
    default Comparator<T> reversed() {
        return (NullsEqual<T>) (a, b) -> compare(b, a);
    }

    @Override
    default Comparator<T> thenComparing(Comparator<? super T> other) {
        var then = Comparator.super.thenComparing(other);
        return (NullsEqual<T>) (a, b) -> a == null && b == null ? 0 : then.compare(a, b);
    }

    @Override
    default <U> Comparator<T> thenComparing(Function<? super T, ? extends U> keyExtractor,
            Comparator<? super U> keyComparator) {
        return thenComparing(Comparator.comparing(keyExtractor, keyComparator));
    }

    @Override
    default <U extends Comparable<? super U>> Comparator<T> thenComparing(
            Function<? super T, ? extends U> keyExtractor) {
        return thenComparing(Comparator.comparing(keyExtractor));
    }

    @Override
    default Comparator<T> thenComparingInt(ToIntFunction<? super T> keyExtractor) {
        return thenComparing(Comparator.comparingInt(keyExtractor));
    }

    @Override
    default Comparator<T> thenComparingLong(ToLongFunction<? super T> keyExtractor) {
        return thenComparing(Comparator.comparingLong(keyExtractor));
    }

    @Override
    default Comparator<T> thenComparingDouble(ToDoubleFunction<? super T> keyExtractor) {
        return thenComparing(Comparator.comparingDouble(keyExtractor));
    }
}
