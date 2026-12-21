/*
 *  Copyright 2014 Alexey Andreev.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
/*
 *  Changed by the brolgac project: renamed from TeaVM's TRandom to java.util.Random,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.io.Serializable;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import brolga.internal.Threads;

public class Random extends Object implements RandomGenerator, Serializable {
    /** Each thread's generator for {@link ThreadLocalRandom}, in a program with threads. */
    private static final class PerThread {
        static final ThreadLocal<Random> GENERATORS = ThreadLocal.withInitial(Random::new);
    }

    /** A stored gaussian value for nextGaussian() */
    private double storedGaussian;

    /** Whether storedGuassian value is valid */
    private boolean haveStoredGaussian;

    // Could be improved more efficiently for JS backend
    private long seed;

    public Random() {
        this((long) (Math.random() * ((1L << 48)) - 1));
    }

    // brolgac: calls setSeed so that a subclass's override sees the seed, as the JDK documents.
    @SuppressWarnings("this-escape")
    public Random(long seed) {
        setSeed(seed);
    }

    public void setSeed(@SuppressWarnings("unused") long seed) {
        this.seed = (seed ^ 0x5DEECE66DL) & ((1L << 48) - 1);
        // brolgac: a new seed discards the stored second gaussian, as the JDK documents.
        haveStoredGaussian = false;
    }

    // brolgac: Random.from, with setSeed refused on the wrapper as the JDK documents.
    public static Random from(RandomGenerator generator) {
        if (generator instanceof Random random) {
            return random;
        }
        return new Wrapper(Objects.requireNonNull(generator));
    }

    private static final class Wrapper extends Random {
        private final RandomGenerator generator;
        private final boolean constructed;

        Wrapper(RandomGenerator generator) {
            this.generator = generator;
            this.constructed = true;
        }

        @Override
        public void setSeed(long seed) {
            if (constructed) {
                throw new UnsupportedOperationException();
            }
        }

        @Override
        protected int next(int bits) {
            return generator.nextInt() >>> (32 - bits);
        }

        @Override
        public int nextInt() {
            return generator.nextInt();
        }

        @Override
        public int nextInt(int bound) {
            return generator.nextInt(bound);
        }

        @Override
        public long nextLong() {
            return generator.nextLong();
        }

        @Override
        public boolean nextBoolean() {
            return generator.nextBoolean();
        }

        @Override
        public void nextBytes(byte[] bytes) {
            generator.nextBytes(bytes);
        }

        @Override
        public float nextFloat() {
            return generator.nextFloat();
        }

        @Override
        public double nextDouble() {
            return generator.nextDouble();
        }

        @Override
        public double nextGaussian() {
            return generator.nextGaussian();
        }
    }

    @Override
    public int nextInt() {
        return next(32);
    }

    @Override
    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive");
        }
        if ((bound & -bound) == bound) {
            return (int) ((bound * (long) next(31)) >> 31);
        }

        int bits;
        int val;
        do {
            bits = next(31);
            val = bits % bound;
        } while (bits - val + (bound - 1) < 0);
        return val;
    }

    protected int next(int bits) {
        if (Threads.cooperative()) {
            if (this instanceof ThreadLocalRandom) {
                return nextOfRunningThread(bits);
            }
        }
        return advance(bits);
    }

    // The arithmetic is apart from next() so that next() is not recursive and stays inlinable.
    private int advance(int bits) {
        var newSeed = (seed * 0x5DEECE66DL + 0xBL) & ((1L << 48) - 1);
        seed = newSeed;
        return (int) (newSeed >> (48 - bits));
    }

    @Override
    public long nextLong() {
        return ((long) nextInt() << 32) + nextInt();
    }

    // brolgac: the documented next(1) and four bytes per nextInt(), low byte first.
    @Override
    public boolean nextBoolean() {
        return next(1) != 0;
    }

    @Override
    public void nextBytes(byte[] bytes) {
        int i = 0;
        while (i < bytes.length) {
            int rnd = nextInt();
            for (int n = Math.min(bytes.length - i, Integer.BYTES); n > 0; n--) {
                bytes[i++] = (byte) rnd;
                rnd >>= Byte.SIZE;
            }
        }
    }

    @Override
    public float nextFloat() {
        return next(24) * 0x1p-24f;
    }

    @Override
    public double nextDouble() {
        return (((long) next(26) << 27) + next(27)) * 0x1p-53;
    }

    /**
     * Generate a random number with Gaussian distribution:
     * centered around 0 with a standard deviation of 1.0.
     */
    // brolgac: the documented polar method, inlined from TeaVM's RandomUtils.pairGaussian.
    @Override
    public double nextGaussian() {
        // The stored second value of a pair belongs to a thread too.
        if (Threads.cooperative()) {
            if (this instanceof ThreadLocalRandom) {
                return ofRunningThread().nextGaussian();
            }
        }
        if (haveStoredGaussian) {
            haveStoredGaussian = false;
            return storedGaussian;
        }
        double v1;
        double v2;
        double s;
        do {
            v1 = 2 * nextDouble() - 1;
            v2 = 2 * nextDouble() - 1;
            s = v1 * v1 + v2 * v2;
        } while (s >= 1 || s == 0);
        double multiplier = StrictMath.sqrt(-2 * StrictMath.log(s) / s);
        storedGaussian = v2 * multiplier;
        haveStoredGaussian = true;
        return v1 * multiplier;
    }

    private static int nextOfRunningThread(int bits) {
        return ofRunningThread().advance(bits);
    }

    private static Random ofRunningThread() {
        return PerThread.GENERATORS.get();
    }

    // brolgac: the sized streams are mapped ranges, so count() draws nothing, as on the JVM.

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
    public IntStream ints(long streamSize) {
        checkSize(streamSize);
        return LongStream.range(0, streamSize).mapToInt(i -> nextInt());
    }

    @Override
    public IntStream ints(long streamSize, int origin, int bound) {
        checkSize(streamSize);
        checkRange(origin, bound);
        return LongStream.range(0, streamSize).mapToInt(i -> nextInt(origin, bound));
    }

    @Override
    public LongStream longs(long streamSize) {
        checkSize(streamSize);
        return LongStream.range(0, streamSize).map(i -> nextLong());
    }

    @Override
    public LongStream longs(long streamSize, long origin, long bound) {
        checkSize(streamSize);
        checkRange(origin, bound);
        return LongStream.range(0, streamSize).map(i -> nextLong(origin, bound));
    }

    @Override
    public DoubleStream doubles(long streamSize) {
        checkSize(streamSize);
        return LongStream.range(0, streamSize).mapToDouble(i -> nextDouble());
    }

    @Override
    public DoubleStream doubles(long streamSize, double origin, double bound) {
        checkSize(streamSize);
        checkRange(origin, bound);
        return LongStream.range(0, streamSize).mapToDouble(i -> nextDouble(origin, bound));
    }
}
