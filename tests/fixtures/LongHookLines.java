import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;

/** Two shutdown hooks that each write one long line, through a stream that takes no lock. */
public class LongHookLines {
    public static void main(String[] args) {
        for (char letter : new char[] {'a', 'b'}) {
            byte[] line = new byte[3000];
            Arrays.fill(line, (byte) letter);
            line[line.length - 1] = '\n';
            Runtime.getRuntime().addShutdownHook(new Thread(() -> write(line)));
        }
    }

    static void write(byte[] line) {
        try {
            new FileOutputStream(FileDescriptor.out).write(line);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
