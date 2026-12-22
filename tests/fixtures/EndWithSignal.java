import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * Asks whether the file MARK can be read just before it ends. {@code wait_window.c} raises a
 * signal inside that call, and no poll or wait of the program follows it. On the JVM the test
 * sends the signal once it has read the line MARK, and {@code PAUSE} gives it the time to arrive.
 * {@code MODE} is how the program ends and what its shutdown does, as {@code exit,quick}.
 */
public class EndWithSignal {
    static volatile long turns;

    public static void main(String[] args) throws Exception {
        String[] mode = System.getenv("MODE").split(",");
        boolean halts = mode[0].equals("halt");
        String kind = mode[1];
        if (kind.equals("delete")) {
            new File(System.getenv("DOOMED")).deleteOnExit();
        } else {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> hook(kind)));
        }
        if (kind.equals("thread")) {
            Thread other = new Thread(() -> {
                for (;;) {
                    turns++;
                    Thread.yield();
                }
            });
            other.setDaemon(true);
            other.start();
        }
        System.out.println("MARK");
        String pause = System.getenv("PAUSE");
        if (pause != null) {
            Thread.sleep(Long.parseLong(pause));
        }
        File marker = new File("MARK");
        marker.canRead();
        if (halts) {
            Runtime.getRuntime().halt(7);
        }
        System.exit(7);
    }

    static void hook(String kind) {
        System.out.println("hook");
        switch (kind) {
            // Longer than a task's turn.
            case "compute" -> {
                long until = System.nanoTime() + 200_000_000L;
                while (System.nanoTime() < until) {
                    turns++;
                }
            }
            case "sleep" -> {
                try {
                    Thread.sleep(600_000);
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }
            case "forever" -> {
                for (;;) {
                    turns++;
                }
            }
            // An open that does not return until the FIFO at FIFO has a writer, which none is.
            case "blocks" -> {
                try (var in = new FileInputStream(System.getenv("FIFO"))) {
                    System.out.println("opened " + in.read());
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            }
            case "exits" -> System.exit(9);
            case "halts" -> Runtime.getRuntime().halt(9);
            default -> { }
        }
        System.out.println("hook done");
    }
}
