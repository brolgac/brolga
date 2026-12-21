package java.util.random;

import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.Supplier;

/**
 * The algorithm names {@link RandomGenerator#of} accepts. Every name the JDK lists is here; one
 * whose class this library does not have throws {@link UnsupportedOperationException} where the
 * JDK returns a generator.
 */
final class RandomAlgorithms {
    private record Algorithm(String name, Supplier<RandomGenerator> factory) {
    }

    private static final String DEFAULT = "L32X64MixRandom";

    private static final List<Algorithm> ALGORITHMS = List.of(
            new Algorithm("L128X1024MixRandom", missing("L128X1024MixRandom")),
            new Algorithm("L128X128MixRandom", missing("L128X128MixRandom")),
            new Algorithm("L128X256MixRandom", missing("L128X256MixRandom")),
            new Algorithm("L32X64MixRandom", missing("L32X64MixRandom")),
            new Algorithm("L64X1024MixRandom", missing("L64X1024MixRandom")),
            new Algorithm("L64X128MixRandom", missing("L64X128MixRandom")),
            new Algorithm("L64X128StarStarRandom", missing("L64X128StarStarRandom")),
            new Algorithm("L64X256MixRandom", missing("L64X256MixRandom")),
            new Algorithm("Random", Random::new),
            new Algorithm("SecureRandom", missing("SecureRandom")),
            new Algorithm("SplittableRandom", missing("SplittableRandom")),
            new Algorithm("Xoroshiro128PlusPlus", missing("Xoroshiro128PlusPlus")),
            new Algorithm("Xoshiro256PlusPlus", missing("Xoshiro256PlusPlus")));

    private RandomAlgorithms() {
    }

    static RandomGenerator of(String name) {
        Objects.requireNonNull(name);
        for (Algorithm algorithm : ALGORITHMS) {
            if (algorithm.name().equals(name)) {
                return algorithm.factory().get();
            }
        }
        throw new IllegalArgumentException(
                "No implementation of the random number generator algorithm \"" + name
                        + "\" is available");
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
