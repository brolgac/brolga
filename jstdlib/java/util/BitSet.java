package java.util;

import java.io.Serializable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.LongBuffer;
import java.util.stream.IntStream;

/**
 * A growable vector of bits stored in 64-bit words. {@link #size()} reports the words held, which
 * grow to the larger of twice the current count and the count a write needs. A set created with
 * an explicit size keeps its words when cloned; any other set is trimmed to the words in use.
 */
public class BitSet implements Cloneable, Serializable {
    private static final long serialVersionUID = 7997698588986878753L;

    private long[] words;

    /** The number of words up to and including the highest nonzero one. */
    private int used;

    /** Whether the constructor fixed the word count, which then survives {@link #clone()}. */
    private boolean fixedSize;

    public BitSet() {
        words = new long[1];
    }

    public BitSet(int nbits) {
        if (nbits < 0) {
            throw new NegativeArraySizeException("nbits < 0: " + nbits);
        }
        words = new long[wordCount(nbits)];
        fixedSize = true;
    }

    private BitSet(long[] words) {
        this.words = words;
        this.used = words.length;
    }

    private static int wordCount(int nbits) {
        return (int) (((long) nbits + 63) >>> 6);
    }

    private static int wordOf(int bitIndex) {
        return bitIndex >>> 6;
    }

    public static BitSet valueOf(long[] longs) {
        int n = longs.length;
        while (n > 0 && longs[n - 1] == 0) {
            n--;
        }
        return new BitSet(Arrays.copyOf(longs, n));
    }

    public static BitSet valueOf(LongBuffer lb) {
        LongBuffer rest = lb.slice();
        int n = rest.remaining();
        while (n > 0 && rest.get(n - 1) == 0) {
            n--;
        }
        long[] longs = new long[n];
        rest.get(longs);
        return new BitSet(longs);
    }

    public static BitSet valueOf(byte[] bytes) {
        return valueOf(ByteBuffer.wrap(bytes));
    }

    public static BitSet valueOf(ByteBuffer bb) {
        ByteBuffer rest = bb.slice().order(ByteOrder.LITTLE_ENDIAN);
        int n = rest.remaining();
        while (n > 0 && rest.get(n - 1) == 0) {
            n--;
        }
        long[] longs = new long[(n + 7) / 8];
        rest.limit(n);
        int i = 0;
        while (rest.remaining() >= 8) {
            longs[i++] = rest.getLong();
        }
        for (int shift = 0; rest.hasRemaining(); shift += 8) {
            longs[i] |= (rest.get() & 0xFFL) << shift;
        }
        return new BitSet(longs);
    }

    public byte[] toByteArray() {
        if (used == 0) {
            return new byte[0];
        }
        int length = 8 * (used - 1);
        for (long last = words[used - 1]; last != 0; last >>>= 8) {
            length++;
        }
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) (words[i >>> 3] >>> ((i & 7) << 3));
        }
        return bytes;
    }

    public long[] toLongArray() {
        return Arrays.copyOf(words, used);
    }

    private static void checkIndex(int bitIndex) {
        if (bitIndex < 0) {
            throw new IndexOutOfBoundsException("bitIndex < 0: " + bitIndex);
        }
    }

    private static void checkFromTo(int fromIndex, int toIndex) {
        if (fromIndex < 0) {
            throw new IndexOutOfBoundsException("fromIndex < 0: " + fromIndex);
        }
        if (toIndex < 0) {
            throw new IndexOutOfBoundsException("toIndex < 0: " + toIndex);
        }
        if (fromIndex > toIndex) {
            throw new IndexOutOfBoundsException("fromIndex: " + fromIndex + " > toIndex: " + toIndex);
        }
    }

    /** Makes room for {@code count} words and marks them in use. */
    private void use(int count) {
        if (words.length < count) {
            words = Arrays.copyOf(words, Math.max(2 * words.length, count));
            fixedSize = false;
        }
        used = Math.max(used, count);
    }

    /** Lowers {@link #used} past any zero words at the top. */
    private void trimUsed() {
        while (used > 0 && words[used - 1] == 0) {
            used--;
        }
    }

    public void flip(int bitIndex) {
        checkIndex(bitIndex);
        int w = wordOf(bitIndex);
        use(w + 1);
        words[w] ^= 1L << bitIndex;
        trimUsed();
    }

    public void flip(int fromIndex, int toIndex) {
        checkFromTo(fromIndex, toIndex);
        if (fromIndex == toIndex) {
            return;
        }
        int first = wordOf(fromIndex);
        int last = wordOf(toIndex - 1);
        use(last + 1);
        long firstMask = -1L << fromIndex;
        long lastMask = -1L >>> -toIndex;
        if (first == last) {
            words[first] ^= firstMask & lastMask;
        } else {
            words[first] ^= firstMask;
            for (int i = first + 1; i < last; i++) {
                words[i] = ~words[i];
            }
            words[last] ^= lastMask;
        }
        trimUsed();
    }

    public void set(int bitIndex) {
        checkIndex(bitIndex);
        int w = wordOf(bitIndex);
        use(w + 1);
        words[w] |= 1L << bitIndex;
    }

    public void set(int bitIndex, boolean value) {
        if (value) {
            set(bitIndex);
        } else {
            clear(bitIndex);
        }
    }

    public void set(int fromIndex, int toIndex) {
        checkFromTo(fromIndex, toIndex);
        if (fromIndex == toIndex) {
            return;
        }
        int first = wordOf(fromIndex);
        int last = wordOf(toIndex - 1);
        use(last + 1);
        long firstMask = -1L << fromIndex;
        long lastMask = -1L >>> -toIndex;
        if (first == last) {
            words[first] |= firstMask & lastMask;
        } else {
            words[first] |= firstMask;
            for (int i = first + 1; i < last; i++) {
                words[i] = -1L;
            }
            words[last] |= lastMask;
        }
    }

    public void set(int fromIndex, int toIndex, boolean value) {
        if (value) {
            set(fromIndex, toIndex);
        } else {
            clear(fromIndex, toIndex);
        }
    }

    public void clear(int bitIndex) {
        checkIndex(bitIndex);
        int w = wordOf(bitIndex);
        if (w >= used) {
            return;
        }
        words[w] &= ~(1L << bitIndex);
        trimUsed();
    }

    public void clear(int fromIndex, int toIndex) {
        checkFromTo(fromIndex, toIndex);
        if (fromIndex == toIndex) {
            return;
        }
        int first = wordOf(fromIndex);
        if (first >= used) {
            return;
        }
        int last = wordOf(toIndex - 1);
        long lastMask = -1L >>> -toIndex;
        if (last >= used) {
            last = used - 1;
            lastMask = -1L;
        }
        long firstMask = -1L << fromIndex;
        if (first == last) {
            words[first] &= ~(firstMask & lastMask);
        } else {
            words[first] &= ~firstMask;
            for (int i = first + 1; i < last; i++) {
                words[i] = 0;
            }
            words[last] &= ~lastMask;
        }
        trimUsed();
    }

    public void clear() {
        while (used > 0) {
            words[--used] = 0;
        }
    }

    public boolean get(int bitIndex) {
        checkIndex(bitIndex);
        int w = wordOf(bitIndex);
        return w < used && (words[w] & (1L << bitIndex)) != 0;
    }

    public BitSet get(int fromIndex, int toIndex) {
        checkFromTo(fromIndex, toIndex);
        int length = length();
        if (length <= fromIndex || fromIndex == toIndex) {
            return new BitSet(0);
        }
        toIndex = Math.min(toIndex, length);
        BitSet result = new BitSet(toIndex - fromIndex);
        int count = wordCount(toIndex - fromIndex);
        int source = wordOf(fromIndex);
        int shift = fromIndex & 63;
        for (int i = 0; i < count; i++, source++) {
            long low = words[source] >>> shift;
            long high = shift != 0 && source + 1 < used ? words[source + 1] << -shift : 0;
            result.words[i] = low | high;
        }
        result.words[count - 1] &= -1L >>> -(toIndex - fromIndex);
        result.used = count;
        result.trimUsed();
        return result;
    }

    public int nextSetBit(int fromIndex) {
        if (fromIndex < 0) {
            throw new IndexOutOfBoundsException("fromIndex < 0: " + fromIndex);
        }
        int w = wordOf(fromIndex);
        if (w >= used) {
            return -1;
        }
        long word = words[w] & (-1L << fromIndex);
        while (word == 0) {
            if (++w == used) {
                return -1;
            }
            word = words[w];
        }
        return w * 64 + Long.numberOfTrailingZeros(word);
    }

    public int nextClearBit(int fromIndex) {
        if (fromIndex < 0) {
            throw new IndexOutOfBoundsException("fromIndex < 0: " + fromIndex);
        }
        int w = wordOf(fromIndex);
        if (w >= used) {
            return fromIndex;
        }
        long word = ~words[w] & (-1L << fromIndex);
        while (word == 0) {
            if (++w == used) {
                return w * 64;
            }
            word = ~words[w];
        }
        return w * 64 + Long.numberOfTrailingZeros(word);
    }

    public int previousSetBit(int fromIndex) {
        if (fromIndex < 0) {
            if (fromIndex == -1) {
                return -1;
            }
            throw new IndexOutOfBoundsException("fromIndex < -1: " + fromIndex);
        }
        int w = wordOf(fromIndex);
        if (w >= used) {
            return length() - 1;
        }
        long word = words[w] & (-1L >>> -(fromIndex + 1));
        while (word == 0) {
            if (w-- == 0) {
                return -1;
            }
            word = words[w];
        }
        return w * 64 + 63 - Long.numberOfLeadingZeros(word);
    }

    public int previousClearBit(int fromIndex) {
        if (fromIndex < 0) {
            if (fromIndex == -1) {
                return -1;
            }
            throw new IndexOutOfBoundsException("fromIndex < -1: " + fromIndex);
        }
        int w = wordOf(fromIndex);
        if (w >= used) {
            return fromIndex;
        }
        long word = ~words[w] & (-1L >>> -(fromIndex + 1));
        while (word == 0) {
            if (w-- == 0) {
                return -1;
            }
            word = ~words[w];
        }
        return w * 64 + 63 - Long.numberOfLeadingZeros(word);
    }

    public int length() {
        if (used == 0) {
            return 0;
        }
        return 64 * (used - 1) + (64 - Long.numberOfLeadingZeros(words[used - 1]));
    }

    public boolean isEmpty() {
        return used == 0;
    }

    public boolean intersects(BitSet set) {
        for (int i = Math.min(used, set.used) - 1; i >= 0; i--) {
            if ((words[i] & set.words[i]) != 0) {
                return true;
            }
        }
        return false;
    }

    public int cardinality() {
        int count = 0;
        for (int i = 0; i < used; i++) {
            count += Long.bitCount(words[i]);
        }
        return count;
    }

    public void and(BitSet set) {
        if (this == set) {
            return;
        }
        while (used > set.used) {
            words[--used] = 0;
        }
        for (int i = 0; i < used; i++) {
            words[i] &= set.words[i];
        }
        trimUsed();
    }

    public void or(BitSet set) {
        if (this == set) {
            return;
        }
        int common = Math.min(used, set.used);
        use(set.used);
        for (int i = 0; i < common; i++) {
            words[i] |= set.words[i];
        }
        if (common < set.used) {
            System.arraycopy(set.words, common, words, common, set.used - common);
        }
    }

    public void xor(BitSet set) {
        int common = Math.min(used, set.used);
        use(set.used);
        for (int i = 0; i < common; i++) {
            words[i] ^= set.words[i];
        }
        if (common < set.used) {
            System.arraycopy(set.words, common, words, common, set.used - common);
        }
        trimUsed();
    }

    public void andNot(BitSet set) {
        for (int i = Math.min(used, set.used) - 1; i >= 0; i--) {
            words[i] &= ~set.words[i];
        }
        trimUsed();
    }

    /** The algorithm the specification of {@code BitSet.hashCode} gives. */
    @Override
    public int hashCode() {
        long h = 1234;
        for (int i = used; --i >= 0;) {
            h ^= words[i] * (i + 1);
        }
        return (int) ((h >> 32) ^ h);
    }

    public int size() {
        return words.length * 64;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof BitSet set)) {
            return false;
        }
        if (this == set) {
            return true;
        }
        if (used != set.used) {
            return false;
        }
        for (int i = 0; i < used; i++) {
            if (words[i] != set.words[i]) {
                return false;
            }
        }
        return true;
    }

    @Override
    public Object clone() {
        BitSet copy = new BitSet(fixedSize ? words.clone() : Arrays.copyOf(words, used));
        copy.used = used;
        copy.fixedSize = fixedSize;
        return copy;
    }

    @Override
    public String toString() {
        StringBuilder b = new StringBuilder("{");
        for (int i = nextSetBit(0); i >= 0; i = i == Integer.MAX_VALUE ? -1 : nextSetBit(i + 1)) {
            if (b.length() > 1) {
                b.append(", ");
            }
            b.append(i);
        }
        return b.append('}').toString();
    }

    /** The set bits in ascending order, read when the terminal operation starts. */
    public IntStream stream() {
        return IntStream.__jrtFromIterator(() -> new PrimitiveIterator.OfInt() {
            private int next = nextSetBit(0);

            @Override
            public boolean hasNext() {
                return next >= 0;
            }

            @Override
            public int nextInt() {
                if (next < 0) {
                    throw new NoSuchElementException();
                }
                int bit = next;
                next = bit == Integer.MAX_VALUE ? -1 : nextSetBit(bit + 1);
                return bit;
            }
        }, Spliterator.ORDERED | Spliterator.DISTINCT | Spliterator.SORTED);
    }
}
