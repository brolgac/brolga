import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** What the JVM promises of identity hash codes, printed without any hash value. */
public class IdentityHash {
    static final class Node implements Cloneable {
        Node copy() throws CloneNotSupportedException {
            return (Node) super.clone();
        }
    }

    static final class Constant {
        int calls;

        @Override
        public int hashCode() {
            calls++;
            return 42;
        }
    }

    enum Color {
        RED,
        GREEN
    }

    static Object create(int i) {
        return switch (i % 5) {
            case 0 -> new Object();
            case 1 -> new Node();
            case 2 -> new int[i % 7];
            case 3 -> "text " + i;
            default -> new byte[i % 500 == 4 ? 10_000 : 3];
        };
    }

    public static void main(String[] args) throws CloneNotSupportedException {
        System.out.println(System.identityHashCode(null));

        List<Object> kept = new ArrayList<>();
        int[] first = new int[2000];
        for (int i = 0; i < first.length; i++) {
            Object value = create(i);
            kept.add(value);
            first[i] = System.identityHashCode(value);
        }

        // Enough garbage for several collections.
        for (int i = 0; i < 100_000; i++) {
            byte[] garbage = new byte[1000];
            garbage[0] = 1;
        }

        boolean stable = true;
        boolean positive = true;
        int multiplesOfEight = 0;
        Set<Integer> distinct = new HashSet<>();
        for (int i = 0; i < first.length; i++) {
            stable &= System.identityHashCode(kept.get(i)) == first[i];
            positive &= first[i] > 0;
            multiplesOfEight += first[i] % 8 == 0 ? 1 : 0;
            distinct.add(first[i]);
        }
        System.out.println("stable " + stable);
        System.out.println("positive " + positive);
        System.out.println("few multiples of eight " + (multiplesOfEight < first.length / 2));
        System.out.println("distinct " + (distinct.size() > first.length - 5));

        // Objects that die at once leave their slots to later ones, which get new hashes.
        Set<Integer> shortLived = new HashSet<>();
        for (int i = 0; i < 20_000; i++) {
            shortLived.add(new Node().hashCode());
        }
        System.out.println("fresh " + (shortLived.size() > 19_990));

        Node node = new Node();
        System.out.println(node.hashCode() == System.identityHashCode(node));
        System.out.println(node.toString().endsWith("@" + Integer.toHexString(node.hashCode())));
        System.out.println(Color.RED.hashCode() == System.identityHashCode(Color.RED));
        int copiedHashes = 0;
        for (int i = 0; i < 64; i++) {
            Node source = new Node();
            if (source.hashCode() == source.copy().hashCode()) {
                copiedHashes++;
            }
            // Cross the inline and slab boundaries with a runtime length.
            int length = switch (i % 4) {
                case 0 -> 1000;
                case 1 -> 1001;
                case 2 -> 4072;
                default -> 4073;
            };
            byte[] bytes = new byte[length];
            bytes[length - 1] = 7;
            int original = bytes.hashCode();
            byte[] copy = bytes.clone();
            if (original == copy.hashCode()) {
                copiedHashes++;
            }
            if (copy[length - 1] != 7 || bytes.hashCode() != original) {
                throw new AssertionError();
            }
        }
        System.out.println("independent clones " + (copiedHashes < 4));

        Constant constant = new Constant();
        int identity = System.identityHashCode(constant);
        System.out.println(constant.calls);
        System.out.println(constant.hashCode());
        System.out.println(identity == System.identityHashCode(constant));
        System.out.println(constant.calls);
    }
}
