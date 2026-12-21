package java.io;

import java.nio.charset.Charset;
import java.util.Locale;
import brolga.internal.NativeFiles;

/**
 * The terminal the program runs on. {@link System#console} returns it only when standard input
 * and output are both terminals, as the JVM does.
 *
 * <p>A read holds the writer's lock and then the reader's until its line ends, so another
 * thread's prompt, output or read waits for it, as on the JVM. {@link #reader} alone holds only
 * its own lock.
 */
public final class Console implements Flushable {
    private static Console instance;

    private final Charset charset;
    private final PrintWriter writer;
    private final BufferedReader reader;

    private Console() {
        charset = NativeFiles.pathCharset();
        writer = new PrintWriter(new OutputStreamWriter(new Output(), charset));
        reader = new BufferedReader(new InputStreamReader(new Input(), charset));
    }

    /** What {@code System.console()} returns. */
    public static Console __jrtSystemConsole() {
        if (instance == null && isTerminal0() != 0) {
            instance = new Console();
        }
        return instance;
    }

    private static native int isTerminal0();

    private static native int echoOff();

    private static native void echoRestore();

    public PrintWriter writer() {
        return writer;
    }

    public Reader reader() {
        return reader;
    }

    public Console format(String format, Object... args) {
        synchronized (writer.lock) {
            writer.format(format, args);
            writer.flush();
        }
        return this;
    }

    public Console format(Locale locale, String format, Object... args) {
        synchronized (writer.lock) {
            writer.format(locale, format, args);
            writer.flush();
        }
        return this;
    }

    public Console printf(String format, Object... args) {
        return format(format, args);
    }

    public Console printf(Locale locale, String format, Object... args) {
        return format(locale, format, args);
    }

    /** The next line without its terminator, or null at the end of input. */
    public String readLine() {
        synchronized (writer.lock) {
            writer.flush();
            try {
                return reader.readLine();
            } catch (IOException e) {
                throw new IOError(e);
            }
        }
    }

    public String readLine(String format, Object... args) {
        synchronized (writer.lock) {
            format(format, args);
            return readLine();
        }
    }

    public String readLine(Locale locale, String format, Object... args) {
        synchronized (writer.lock) {
            format(locale, format, args);
            return readLine();
        }
    }

    /** As {@link #readLine()}, with what is typed not shown. */
    public char[] readPassword() {
        return readHidden("");
    }

    public char[] readPassword(String format, Object... args) {
        return readHidden(String.format(format, args));
    }

    public char[] readPassword(Locale locale, String format, Object... args) {
        return readHidden(String.format(locale, format, args));
    }

    /** Turns echo off before the prompt appears, so that nothing typed in answer to it shows. */
    private char[] readHidden(String prompt) {
        String line;
        synchronized (writer.lock) {
            // A read through reader() ends first, so that what it waits for is still shown.
            synchronized (reader.lock) {
                int rc = echoOff();
                if (rc < 0) {
                    throw new IOError(new IOException(NativeFiles.message(-rc)));
                }
                try {
                    writer.print(prompt);
                    line = readLine();
                } finally {
                    echoRestore();
                }
            }
            // The newline typed to end the password was not shown either.
            writer.println();
            writer.flush();
        }
        return line == null ? null : line.toCharArray();
    }

    @Override
    public void flush() {
        writer.flush();
    }

    public Charset charset() {
        return charset;
    }

    public boolean isTerminal() {
        return true;
    }

    private static final class Input extends InputStream {
        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            int n = NativeFiles.read(0, b, off, len);
            if (n < 0) {
                throw new IOException(NativeFiles.message(-n));
            }
            return n == 0 ? -1 : n;
        }
    }

    private static final class Output extends OutputStream {
        @Override
        public void write(int b) throws IOException {
            write(new byte[] { (byte) b }, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            int rc = NativeFiles.write(1, b, off, len);
            if (rc < 0) {
                throw new IOException(NativeFiles.message(-rc));
            }
        }
    }
}
