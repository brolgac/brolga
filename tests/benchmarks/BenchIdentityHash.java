import java.util.HashMap;

/**
 * Identity-hashed objects as {@code HashMap} keys. The arguments are the number of keys, the number
 * of rounds, the number of passes of {@code get} in each round, and optionally {@code fresh}, which
 * hashes new keys in every round.
 */
public class BenchIdentityHash {
    static final class Key {}

    static Key[] keys(int count) {
        Key[] keys = new Key[count];
        for (int i = 0; i < count; i++) {
            keys[i] = new Key();
        }
        return keys;
    }

    public static void main(String[] args) {
        int count = Integer.parseInt(args[0]);
        int rounds = Integer.parseInt(args[1]);
        int passes = Integer.parseInt(args[2]);
        boolean fresh = args.length > 3 && args[3].equals("fresh");

        Key[] keys = keys(count);
        long sum = 0;
        for (int round = 0; round < rounds; round++) {
            if (fresh) {
                keys = keys(count);
            }
            HashMap<Key, Integer> map = new HashMap<>();
            for (int i = 0; i < count; i++) {
                map.put(keys[i], i);
            }
            for (int pass = 0; pass < passes; pass++) {
                for (int i = 0; i < count; i++) {
                    sum += map.get(keys[i]);
                }
            }
        }
        System.out.println(sum);
    }
}
