import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

// One thread feeds another through a FIFO.
public class BlockingPipe {
    public static void main(String[] args) throws Exception {
        Thread reader = new Thread(() -> {
            try (FileInputStream in = new FileInputStream("pipe")) {
                System.out.println("read " + in.read());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        Thread writer = new Thread(() -> {
            try (FileOutputStream out = new FileOutputStream("pipe")) {
                out.write(7);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        System.out.println("ready");
        reader.start();
        writer.start();
        reader.join();
        writer.join();
    }
}
