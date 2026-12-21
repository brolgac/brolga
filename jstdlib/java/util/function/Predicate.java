package java.util.function;

import java.util.Objects;

@FunctionalInterface
public interface Predicate<T> {
    boolean test(T t);

    default Predicate<T> and(Predicate<? super T> other) {
        Objects.requireNonNull(other);
        return (t) -> test(t) && other.test(t);
    }

    default Predicate<T> or(Predicate<? super T> other) {
        Objects.requireNonNull(other);
        return (t) -> test(t) || other.test(t);
    }

    default Predicate<T> negate() {
        return (t) -> !test(t);
    }

    /** Tests whether its argument equals `target` by `Objects.equals`. */
    static <T> Predicate<T> isEqual(Object target) {
        return target == null ? Objects::isNull : target::equals;
    }

    static <T> Predicate<T> not(Predicate<? super T> target) {
        Objects.requireNonNull(target);
        @SuppressWarnings("unchecked")
        Predicate<T> negated = (Predicate<T>) target.negate();
        return negated;
    }
}
