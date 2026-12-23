import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.util.Arrays;

/**
 * Writes more than a pipe holds into the FIFO that {@code FIFO} names, which only a shutdown hook
 * reads. {@code WRITER} picks who writes and {@code MODE} how the shutdown begins. The reader
 * overwrites the array once the write is under way, which must not change what is written.
 */
public class DrainedWrite {
    static final int LENGTH = 1 << 18;
    static volatile boolean hookStarted;
    static volatile boolean written;
    static RandomAccessFile holder;
    static final byte[] bytes = new byte[LENGTH];

    public static void main(String[] args) throws Exception {
        String mode = System.getenv("MODE");
        String writer = System.getenv("WRITER");
        for (int i = 0; i < LENGTH; i++) {
            bytes[i] = at(i);
        }
        String fifo = System.getenv("FIFO");
        // Holds both ends open, so that neither stream waits for the other to be opened.
        holder = new RandomAccessFile(fifo, "rw");
        FileOutputStream in = new FileOutputStream(fifo);
        FileInputStream out = new FileInputStream(fifo);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            hookStarted = true;
            drain(out);
        }));
        switch (writer) {
            case "hook" -> Runtime.getRuntime().addShutdownHook(new Thread(() -> write(in)));
            case "daemon" -> {
                Thread daemon = new Thread(() -> {
                    while (!hookStarted) {
                        Thread.yield();
                    }
                    write(in);
                });
                daemon.setDaemon(true);
                daemon.start();
            }
            // The first thread writes, and the signal finds it there.
            case "main" -> {}
            default -> throw new IllegalArgumentException(writer);
        }
        switch (mode) {
            case "exit" -> System.exit(0);
            case "natural" -> {}
            case "signal" -> {
                System.out.println("ready");
                if (writer.equals("main")) {
                    write(in);
                }
                Thread.sleep(60_000);
            }
            default -> throw new IllegalArgumentException(mode);
        }
    }

    static byte at(int index) {
        // The bytes start with MARK, which {@code write_window.c} watches for.
        return index < 4 ? (byte) "MARK".charAt(index) : (byte) (index % 251);
    }

    static void write(FileOutputStream in) {
        try {
            in.write(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        System.out.println("written");
        written = true;
    }

    static void drain(FileInputStream out) {
        byte[] block = new byte[4096];
        int read = 0;
        try {
            while (read < LENGTH) {
                int count = out.read(block);
                for (int i = 0; i < count; i++) {
                    if (block[i] != at(read + i)) {
                        System.out.println("wrong byte at " + (read + i));
                        return;
                    }
                }
                read += count;
                Arrays.fill(bytes, (byte) 0);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        System.out.println("drained " + read);
        // The process ends with its last hook, so this one stays until the writer has said so.
        while (!written) {
            Thread.yield();
        }
    }
}
