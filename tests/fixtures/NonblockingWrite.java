import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * With a shutdown hook, writes more to standard output than its pipe holds. The test gives it a
 * pipe that does not block. {@code MODE} picks whether the write comes before the shutdown or in
 * the hook.
 */
public class NonblockingWrite {
    public static void main(String[] args) {
        String mode = System.getenv("MODE");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (mode.equals("during")) {
                write();
            }
            System.err.println("hook");
        }));
        if (mode.equals("before")) {
            write();
        }
    }

    static void write() {
        FileOutputStream out = new FileOutputStream(FileDescriptor.out);
        // Not a divisor of what a pipe holds, so that one write goes in part.
        byte[] block = new byte[5000];
        int written = 0;
        try {
            for (int i = 0; i < 64; i++) {
                out.write(block);
                written += block.length;
            }
            System.err.println("wrote all");
        } catch (IOException e) {
            System.err.println(written + " then " + e.getMessage());
        }
    }
}
