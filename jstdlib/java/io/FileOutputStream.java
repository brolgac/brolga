package java.io;

import java.util.Objects;
import brolga.internal.NativeFiles;

/** Writes bytes to a file through its descriptor, unbuffered. */
public class FileOutputStream extends OutputStream {
    private final FileDescriptor descriptor;
    private boolean closed;

    public FileOutputStream(String name) throws FileNotFoundException {
        this(new File(Objects.requireNonNull(name)), false);
    }

    public FileOutputStream(String name, boolean append) throws FileNotFoundException {
        this(new File(Objects.requireNonNull(name)), append);
    }

    public FileOutputStream(File file) throws FileNotFoundException {
        this(file, false);
    }

    public FileOutputStream(File file, boolean append) throws FileNotFoundException {
        int flags = NativeFiles.WRITE | NativeFiles.CREATE
                | (append ? NativeFiles.APPEND : NativeFiles.TRUNCATE);
        descriptor = new FileDescriptor(FileInputStream.openFile(file, flags));
    }

    public FileOutputStream(FileDescriptor fdObj) {
        descriptor = Objects.requireNonNull(fdObj);
    }

    public final FileDescriptor getFD() throws IOException {
        return descriptor;
    }

    private void ensureOpen() throws IOException {
        if (closed || !descriptor.valid()) {
            throw new IOException("Stream Closed");
        }
    }

    @Override
    public void write(int b) throws IOException {
        write(new byte[] { (byte) b }, 0, 1);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        if (off < 0 || len < 0 || len > b.length - off) {
            throw new IndexOutOfBoundsException();
        }
        ensureOpen();
        int rc = NativeFiles.write(descriptor.number(), b, off, len);
        if (rc < 0) {
            throw new IOException(NativeFiles.message(-rc));
        }
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        int number = descriptor.take();
        int rc = number < 0 ? 0 : NativeFiles.close(number);
        if (rc < 0) {
            throw new IOException(NativeFiles.message(-rc));
        }
    }
}
