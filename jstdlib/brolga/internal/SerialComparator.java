package brolga.internal;

import java.io.Serializable;
import java.util.Comparator;

/**
 * What a lambda is where the documentation promises a serializable comparator. A cast to
 * {@code Comparator<T> & Serializable} does the same, but leaves casts in the code that can throw,
 * and with one of those {@code String} would have to be initialized at run time.
 */
@FunctionalInterface
public interface SerialComparator<T> extends Comparator<T>, Serializable {
}
