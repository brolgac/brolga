package java.util;

import java.util.random.RandomGenerator;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/**
 * A generator whose instances can be split into independent ones. The API does not fix the values
 * of a seeded sequence, so none of the JDK's are reproduced; the sampler tests check the
 * distribution.
 *
 * <p>The sequence is SplitMix, from Steele, Lea and Flood, "Fast splittable pseudorandom number
 * generators" (OOPSLA 2014): a counter that grows by an odd step, mixed on output by the
 * finalizer of Vigna's public-domain {@code splitmix64.c}. The root instance uses the step of that
 * file. A split instance takes its counter and its step from two draws of its source; the step is
 * the same finalizer applied to the draw moved on by the root step, made odd, and taken again
 * while its binary digits change fewer than 24 times between neighbours, since a step with long
 * runs makes sibling sequences overlap.
 *
 * <p>Threads take turns and switch only in blocking calls and callbacks, and the methods call
 * program code only through a {@code source} argument, so the counter is one plain field.
 */
public final class SplittableRandom implements RandomGenerator, RandomGenerator.SplittableGenerator {
    /** The step of Vigna's splitmix64: 2^64 divided by the golden ratio, rounded to an odd number. */
    private static final long ROOT_STEP = 0x9e3779b97f4a7c15L;

    private long counter;
    private final long step;

    public SplittableRandom(long seed) {
        this(seed, ROOT_STEP);
    }

    public SplittableRandom() {
        this(Double.doubleToRawLongBits(Math.random()) ^ System.nanoTime(), ROOT_STEP);
    }

    private SplittableRandom(long counter, long step) {
        this.counter = counter;
        this.step = step;
    }

    /**
     * The output mix of Vigna's splitmix64.c. Its shifts and multipliers are not primes but the
     * "Mix13" variant of David Stafford's "Better Bit Mixing" (2011), found by a search for the
     * constants whose output bits each flip for about half of all one-bit changes of the input.
     */
    private static long finish(long z) {
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return z ^ (z >>> 31);
    }

    private static long stepFrom(long draw) {
        long z = draw;
        while (true) {
            z = finish(z + ROOT_STEP) | 1L;
            if (Long.bitCount(z ^ (z >>> 1)) >= 24) {
                return z;
            }
        }
    }

    private static void checkSize(long streamSize) {
        if (streamSize < 0) {
            throw new IllegalArgumentException("size must be non-negative");
        }
    }

    private static void checkRange(long origin, long bound) {
        if (origin >= bound) {
            throw new IllegalArgumentException("bound must be greater than origin");
        }
    }

    private static void checkRange(double origin, double bound) {
        if (!(Double.NEGATIVE_INFINITY < origin && origin < bound && bound < Double.POSITIVE_INFINITY)) {
            throw new IllegalArgumentException("bound must be greater than origin");
        }
    }

    @Override
    public SplittableRandom split() {
        return split(this);
    }

    @Override
    public SplittableRandom split(SplittableGenerator source) {
        long newCounter = source.nextLong();
        return new SplittableRandom(newCounter, stepFrom(source.nextLong()));
    }

    @Override
    public int nextInt() {
        return (int) (nextLong() >>> 32);
    }

    @Override
    public long nextLong() {
        counter += step;
        return finish(counter);
    }

    @Override
    public void nextBytes(byte[] bytes) {
        SplittableGenerator.super.nextBytes(bytes);
    }

    @Override
    public Stream<SplittableGenerator> splits() {
        return splits(this);
    }

    @Override
    public Stream<SplittableGenerator> splits(long streamSize) {
        return splits(streamSize, this);
    }

    @Override
    public Stream<SplittableGenerator> splits(SplittableGenerator source) {
        Objects.requireNonNull(source, "source should be non-null");
        return Stream.generate(() -> split(source));
    }

    @Override
    public Stream<SplittableGenerator> splits(long streamSize, SplittableGenerator source) {
        checkSize(streamSize);
        Objects.requireNonNull(source, "source should be non-null");
        return LongStream.range(0, streamSize).<SplittableGenerator>mapToObj(i -> split(source));
    }

    @Override
    public IntStream ints(long streamSize) {
        checkSize(streamSize);
        return LongStream.range(0, streamSize).mapToInt(i -> nextInt());
    }

    @Override
    public IntStream ints() {
        return IntStream.generate(this::nextInt);
    }

    @Override
    public IntStream ints(long streamSize, int randomNumberOrigin, int randomNumberBound) {
        checkSize(streamSize);
        checkRange(randomNumberOrigin, randomNumberBound);
        return LongStream.range(0, streamSize)
                .mapToInt(i -> nextInt(randomNumberOrigin, randomNumberBound));
    }

    @Override
    public IntStream ints(int randomNumberOrigin, int randomNumberBound) {
        checkRange(randomNumberOrigin, randomNumberBound);
        return IntStream.generate(() -> nextInt(randomNumberOrigin, randomNumberBound));
    }

    @Override
    public LongStream longs(long streamSize) {
        checkSize(streamSize);
        return LongStream.range(0, streamSize).map(i -> nextLong());
    }

    @Override
    public LongStream longs() {
        return LongStream.generate(this::nextLong);
    }

    @Override
    public LongStream longs(long streamSize, long randomNumberOrigin, long randomNumberBound) {
        checkSize(streamSize);
        checkRange(randomNumberOrigin, randomNumberBound);
        return LongStream.range(0, streamSize)
                .map(i -> nextLong(randomNumberOrigin, randomNumberBound));
    }

    @Override
    public LongStream longs(long randomNumberOrigin, long randomNumberBound) {
        checkRange(randomNumberOrigin, randomNumberBound);
        return LongStream.generate(() -> nextLong(randomNumberOrigin, randomNumberBound));
    }

    @Override
    public DoubleStream doubles(long streamSize) {
        checkSize(streamSize);
        return LongStream.range(0, streamSize).mapToDouble(i -> nextDouble());
    }

    @Override
    public DoubleStream doubles() {
        return DoubleStream.generate(this::nextDouble);
    }

    @Override
    public DoubleStream doubles(long streamSize, double randomNumberOrigin,
            double randomNumberBound) {
        checkSize(streamSize);
        checkRange(randomNumberOrigin, randomNumberBound);
        return LongStream.range(0, streamSize)
                .mapToDouble(i -> nextDouble(randomNumberOrigin, randomNumberBound));
    }

    @Override
    public DoubleStream doubles(double randomNumberOrigin, double randomNumberBound) {
        checkRange(randomNumberOrigin, randomNumberBound);
        return DoubleStream.generate(() -> nextDouble(randomNumberOrigin, randomNumberBound));
    }
}
