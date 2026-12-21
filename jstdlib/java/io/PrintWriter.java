package java.io;

import java.nio.charset.Charset;
import java.util.Formatter;
import java.util.Locale;
import java.util.Objects;

/**
 * A writer that prints text and records I/O errors instead of throwing them. A writer over an
 * output stream buffers through a {@link BufferedWriter}; with automatic flushing, println
 * flushes, and so do printf and format.
 *
 * <p>Every method holds {@code lock}, the wrapped writer, for its whole output, so a line and its
 * end are one step to another thread. An object's {@code toString} runs before the lock, as the
 * JVM's lock map shows.
 */
public class PrintWriter extends Writer {
    protected Writer out;
    private final boolean autoFlush;
    private boolean failed;

    public PrintWriter(Writer out) {
        this(out, false);
    }

    public PrintWriter(Writer out, boolean autoFlush) {
        super(out);
        this.out = out;
        this.autoFlush = autoFlush;
    }

    public PrintWriter(OutputStream out) {
        this(out, false);
    }

    public PrintWriter(OutputStream out, boolean autoFlush) {
        this(buffered(out, out instanceof PrintStream ps ? ps.charset() : Charset.defaultCharset()),
                autoFlush);
    }

    public PrintWriter(OutputStream out, boolean autoFlush, Charset charset) {
        this(buffered(out, charset), autoFlush);
    }

    public PrintWriter(String fileName) throws FileNotFoundException {
        this(openFile(fileName, Charset.defaultCharset()), false);
    }

    public PrintWriter(String fileName, String csn)
            throws FileNotFoundException, UnsupportedEncodingException {
        this(openFile(fileName, PrintStream.charsetFor(csn)), false);
    }

    public PrintWriter(String fileName, Charset charset) throws IOException {
        this(openFile(fileName, charset), false);
    }

    public PrintWriter(File file) throws FileNotFoundException {
        this(openFile(file, Charset.defaultCharset()), false);
    }

    public PrintWriter(File file, String csn)
            throws FileNotFoundException, UnsupportedEncodingException {
        this(openFile(file, PrintStream.charsetFor(csn)), false);
    }

    public PrintWriter(File file, Charset charset) throws IOException {
        this(openFile(file, charset), false);
    }

    private static Writer buffered(OutputStream stream, Charset charset) {
        return new BufferedWriter(new OutputStreamWriter(stream,
                Objects.requireNonNull(charset, "charset")));
    }

    private static Writer openFile(String name, Charset charset) throws FileNotFoundException {
        Objects.requireNonNull(charset, "charset");
        return buffered(new FileOutputStream(name), charset);
    }

    private static Writer openFile(File file, Charset charset) throws FileNotFoundException {
        Objects.requireNonNull(charset, "charset");
        return buffered(new FileOutputStream(file), charset);
    }

    private void ensureOpen() throws IOException {
        if (out == null) {
            throw new IOException("Stream closed");
        }
    }

    @Override
    public void flush() {
        synchronized (lock) {
            try {
                ensureOpen();
                out.flush();
            } catch (IOException e) {
                failed = true;
            }
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            try {
                if (out != null) {
                    out.close();
                    out = null;
                }
            } catch (IOException e) {
                failed = true;
            }
        }
    }

    public boolean checkError() {
        if (out != null) {
            flush();
        }
        return failed;
    }

    protected void setError() {
        failed = true;
    }

    protected void clearError() {
        failed = false;
    }

    @Override
    public void write(int c) {
        synchronized (lock) {
            try {
                ensureOpen();
                out.write(c);
            } catch (IOException e) {
                failed = true;
            }
        }
    }

    @Override
    public void write(char[] buf, int off, int len) {
        synchronized (lock) {
            try {
                ensureOpen();
                out.write(buf, off, len);
            } catch (IOException e) {
                failed = true;
            }
        }
    }

    @Override
    public void write(char[] buf) {
        write(buf, 0, buf.length);
    }

    @Override
    public void write(String s, int off, int len) {
        synchronized (lock) {
            try {
                ensureOpen();
                out.write(s, off, len);
            } catch (IOException e) {
                failed = true;
            }
        }
    }

    @Override
    public void write(String s) {
        write(s, 0, s.length());
    }

    private void endLine() {
        synchronized (lock) {
            try {
                ensureOpen();
                out.write(System.lineSeparator());
                if (autoFlush) {
                    out.flush();
                }
            } catch (IOException e) {
                failed = true;
            }
        }
    }

    public void print(boolean b) {
        write(String.valueOf(b));
    }

    public void print(char c) {
        write(c);
    }

    public void print(int i) {
        write(String.valueOf(i));
    }

    public void print(long l) {
        write(String.valueOf(l));
    }

    public void print(float f) {
        write(String.valueOf(f));
    }

    public void print(double d) {
        write(String.valueOf(d));
    }

    public void print(char[] s) {
        write(s);
    }

    public void print(String s) {
        write(String.valueOf(s));
    }

    public void print(Object obj) {
        write(String.valueOf(obj));
    }

    public void println() {
        endLine();
    }

    public void println(boolean x) {
        synchronized (lock) {
            print(x);
            println();
        }
    }

    public void println(char x) {
        synchronized (lock) {
            print(x);
            println();
        }
    }

    public void println(int x) {
        synchronized (lock) {
            print(x);
            println();
        }
    }

    public void println(long x) {
        synchronized (lock) {
            print(x);
            println();
        }
    }

    public void println(float x) {
        synchronized (lock) {
            print(x);
            println();
        }
    }

    public void println(double x) {
        synchronized (lock) {
            print(x);
            println();
        }
    }

    public void println(char[] x) {
        synchronized (lock) {
            print(x);
            println();
        }
    }

    public void println(String x) {
        synchronized (lock) {
            print(x);
            println();
        }
    }

    public void println(Object x) {
        String s = String.valueOf(x);
        synchronized (lock) {
            print(s);
            println();
        }
    }

    @Override
    public PrintWriter append(CharSequence csq) {
        write(String.valueOf(csq));
        return this;
    }

    @Override
    public PrintWriter append(CharSequence csq, int start, int end) {
        if (csq == null) {
            csq = "null";
        }
        return append(csq.subSequence(start, end));
    }

    public PrintWriter printf(String format, Object... args) {
        return format(format, args);
    }

    public PrintWriter printf(Locale l, String format, Object... args) {
        return format(l, format, args);
    }

    public PrintWriter format(String format, Object... args) {
        return format(Locale.getDefault(Locale.Category.FORMAT), format, args);
    }

    /** Formats into this writer through a Formatter that appends here, then flushes when auto-flushing. */
    public PrintWriter format(Locale l, String format, Object... args) {
        synchronized (lock) {
            new Formatter(this, l).format(l, format, args);
            if (autoFlush) {
                flush();
            }
            return this;
        }
    }

    @Override
    public PrintWriter append(char c) {
        write(c);
        return this;
    }
}
