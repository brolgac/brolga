import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * A program with a shutdown hook writes an array longer than a FIFO holds. The test runs it with too
 * little memory for a second array of that length.
 */
public class WriteCopyMemory {
    public static void main(String[] args) throws IOException {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook")));
        String fifo = System.getenv("FIFO");
        RandomAccessFile ends = new RandomAccessFile(fifo, "rw");
        FileInputStream in = new FileInputStream(fifo);
        FileOutputStream out = new FileOutputStream(fifo);
        byte[] large = new byte[200_000_000];
        try {
            out.write(large);
            System.out.println("written");
        } catch (OutOfMemoryError e) {
            System.out.println("refused: " + e.getMessage());
        }
        // Linux decides whether part of the array went out before the write had to wait.
        in.readNBytes(in.available());
        out.write("small".getBytes());
        System.out.println(new String(in.readNBytes(5)));
        ends.close();
    }
}
