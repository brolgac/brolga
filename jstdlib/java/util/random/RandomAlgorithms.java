package java.util.random;

import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.function.Supplier;

/**
 * The algorithm names {@link RandomGenerator#of} accepts. Every name the JDK lists is here; one
 * whose class this library does not have throws {@link UnsupportedOperationException} where the
 * JDK returns a generator.
 */
final class RandomAlgorithms {
    /** Which of the generator interfaces an algorithm's class implements. */
    private enum Kind {
        /** Only {@code RandomGenerator}. */
        PLAIN,
        /** {@code StreamableGenerator}, not {@code SplittableGenerator}. */
        STREAMABLE,
        /** {@code SplittableGenerator}, which extends {@code StreamableGenerator}. */
        SPLITTABLE;

        boolean streamable() {
            return this != PLAIN;
        }

        boolean splittable() {
            return this == SPLITTABLE;
        }
    }

    private record Algorithm(String name, Supplier<RandomGenerator> factory, Kind kind) {
    }

    private static final String DEFAULT = "L32X64MixRandom";

    private static final List<Algorithm> ALGORITHMS = List.of(
            new Algorithm("L128X1024MixRandom", missing("L128X1024MixRandom"), Kind.SPLITTABLE),
            new Algorithm("L128X128MixRandom", missing("L128X128MixRandom"), Kind.SPLITTABLE),
            new Algorithm("L128X256MixRandom", missing("L128X256MixRandom"), Kind.SPLITTABLE),
            new Algorithm("L32X64MixRandom", missing("L32X64MixRandom"), Kind.SPLITTABLE),
            new Algorithm("L64X1024MixRandom", missing("L64X1024MixRandom"), Kind.SPLITTABLE),
            new Algorithm("L64X128MixRandom", missing("L64X128MixRandom"), Kind.SPLITTABLE),
            new Algorithm("L64X128StarStarRandom", missing("L64X128StarStarRandom"),
                    Kind.SPLITTABLE),
            new Algorithm("L64X256MixRandom", missing("L64X256MixRandom"), Kind.SPLITTABLE),
            new Algorithm("Random", Random::new, Kind.PLAIN),
            new Algorithm("SecureRandom", missing("SecureRandom"), Kind.PLAIN),
            new Algorithm("SplittableRandom", SplittableRandom::new, Kind.SPLITTABLE),
            new Algorithm("Xoroshiro128PlusPlus", missing("Xoroshiro128PlusPlus"), Kind.STREAMABLE),
            new Algorithm("Xoshiro256PlusPlus", missing("Xoshiro256PlusPlus"), Kind.STREAMABLE));

    private RandomAlgorithms() {
    }

    static RandomGenerator of(String name) {
        return find(name).factory().get();
    }

    static RandomGenerator.StreamableGenerator streamable(String name) {
        Algorithm algorithm = find(name);
        requireInterface(algorithm.kind().streamable(), name, "StreamableGenerator");
        return (RandomGenerator.StreamableGenerator) algorithm.factory().get();
    }

    static RandomGenerator.SplittableGenerator splittable(String name) {
        Algorithm algorithm = find(name);
        requireInterface(algorithm.kind().splittable(), name, "SplittableGenerator");
        return (RandomGenerator.SplittableGenerator) algorithm.factory().get();
    }

    private static Algorithm find(String name) {
        Objects.requireNonNull(name);
        for (Algorithm algorithm : ALGORITHMS) {
            if (algorithm.name().equals(name)) {
                return algorithm;
            }
        }
        throw new IllegalArgumentException(
                "No implementation of the random number generator algorithm \"" + name
                        + "\" is available");
    }

    private static void requireInterface(boolean has, String name, String kind) {
        if (!has) {
            throw new IllegalArgumentException(
                    "The random number generator algorithm \"" + name
                            + "\" is not implemented with the interface \"" + kind + "\"");
        }
    }

    static RandomGenerator defaultGenerator() {
        return of(DEFAULT);
    }

    private static Supplier<RandomGenerator> missing(String name) {
        return () -> {
            throw new UnsupportedOperationException(
                    "The random number generator algorithm \"" + name
                            + "\" has no implementation in this library");
        };
    }
}
