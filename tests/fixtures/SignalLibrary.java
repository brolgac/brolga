import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Programs a signal reaches while library code runs. `MODE` picks what the program does when it
 * arrives. Each prints `ready` once the signal may be sent, and the hook reports what it finds.
 */
public class SignalLibrary {
    /** Entries that fill a map of 2^20 bins, so that one more moves every entry to new bins. */
    static final int FULL = 3 << 18;

    /** Enough values that sorting them takes far longer than the signal takes to arrive. */
    static final int SORTED = 4 << 20;

    static volatile boolean forever = true;
    static long work;
    static ConcurrentHashMap<Integer, Integer> map;
    static final List<Integer> list = new ArrayList<>(List.of(1, 2, 3));

    public static void main(String[] args) throws IOException {
        String mode = System.getenv("MODE");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> hook(mode)));
        switch (mode) {
            case "mapGrowing" -> {
                map = new ConcurrentHashMap<>();
                for (int i = 0; i < FULL; i++) {
                    map.put(key(i), i);
                }
                ready();
                map.put(key(FULL), FULL);
                while (forever) {
                    work++;
                }
            }
            // Loops of program code whose every step is a library call.
            case "listLoop" -> {
                ready();
                while (forever) {
                    work += list.size();
                }
            }
            case "mapLoop" -> {
                map = new ConcurrentHashMap<>();
                map.put(1, 1);
                ready();
                while (forever) {
                    work += map.get(1);
                }
            }
            // A loop of program code with no code of its own left in its body: one inlined
            // library call and one inlined program call.
            case "callsLoop" -> {
                StringBuilder text = new StringBuilder("ab");
                ready();
                while (true) {
                    text.setLength(1);
                    step();
                }
            }
            // The signal comes during the sort, so it is still pending when the open of a FIFO
            // that no one writes begins.
            case "sortThenFifo" -> {
                int[] values = new int[SORTED];
                int next = 1;
                for (int i = 0; i < values.length; i++) {
                    next = next * 1103515245 + 12345;
                    values[i] = next;
                }
                ready();
                Arrays.sort(values);
                try (FileInputStream in = new FileInputStream(System.getenv("FIFO"))) {
                    System.out.println("read " + in.read());
                }
            }
            // Opening a FIFO waits for a writer, and reading it waits for bytes. Neither comes.
            case "fifo" -> {
                ready();
                try (FileInputStream in = new FileInputStream(System.getenv("FIFO"))) {
                    System.out.println("read " + in.read());
                }
            }
            default -> throw new IllegalArgumentException(mode);
        }
    }

    static void hook(String mode) {
        if (mode.equals("mapGrowing")) {
            int found = 0;
            for (int i = 0; i < FULL; i++) {
                Integer value = map.get(key(i));
                if (value != null && value == i) {
                    found++;
                }
            }
            System.out.println("hook found " + found + " of " + FULL);
        } else {
            System.out.println("hook");
        }
    }

    /**
     * Keys in pairs, put one after the other. A pair shares a bin until the map has 2^21 bins,
     * which split it: the odd key's hash differs in bit 20, and in bit 4 so that `h ^ (h >>> 16)`
     * still matches below bit 20.
     */
    static int key(int i) {
        return (i >> 1) ^ ((i & 1) * 0x100010);
    }

    static void step() {
        work++;
    }

    static void ready() {
        System.out.println("ready");
    }
}
