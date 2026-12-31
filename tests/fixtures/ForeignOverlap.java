import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/**
 * Every pair of slices of six bytes, over an array and outside the heap: the overlap is the bytes
 * that both cover. OpenJDK 25 gives a longer slice when one lies inside the other (JDK-8391831).
 */
public class ForeignOverlap {
    static final int SIZE = 6;

    static int wrong(MemorySegment whole) {
        int wrong = 0;
        for (int a = 0; a <= SIZE; a++) {
            for (int b = a; b <= SIZE; b++) {
                for (int c = 0; c <= SIZE; c++) {
                    for (int d = c; d <= SIZE; d++) {
                        var found = whole.asSlice(a, b - a).asOverlappingSlice(whole.asSlice(c, d - c));
                        int start = Math.max(a, c);
                        int end = Math.min(b, d);
                        boolean right = found
                                .map(s -> s.address() - whole.address() == start && s.byteSize() == end - start)
                                .orElse(end <= start);
                        if (!right) {
                            wrong++;
                            System.out.println(a + "-" + b + " and " + c + "-" + d + ": " + found);
                        }
                    }
                }
            }
        }
        return wrong;
    }

    public static void main(String[] args) {
        System.out.println("array " + wrong(MemorySegment.ofArray(new byte[SIZE])));
        try (var arena = Arena.ofConfined()) {
            System.out.println("native " + wrong(arena.allocate(SIZE)));
        }
    }
}
