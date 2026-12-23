import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;

/** Writes one long line while a second thread is ready to print. It has a hook, which does nothing. */
public class LineBesideThread {
    public static void main(String[] args) throws IOException, InterruptedException {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {}));
        byte[] line = new byte[3000];
        Arrays.fill(line, (byte) '.');
        line[line.length - 1] = '\n';
        // The line starts with MARK, which {@code write_window.c} watches for.
        System.arraycopy("MARK".getBytes(), 0, line, 0, 4);
        Thread beside = new Thread(() -> System.out.println("beside"));
        beside.start();
        new FileOutputStream(FileDescriptor.out).write(line);
        beside.join();
    }
}
