package java.io;

/**
 * A buffered reader that counts lines. Each '\n', '\r' and "\r\n" ends a line, and so does the
 * end of input after chars that no terminator followed. {@link #read()} returns '\n' for every
 * terminator; {@link #read(char[], int, int)} returns the chars as they are.
 * A read holds {@code lock} until it has counted what it read, as the JVM's lock map shows.
 */
public class LineNumberReader extends BufferedReader {
    private int lineNumber;
    private boolean afterCR;
    private boolean midLine;
    private int lineNumberAtMark;
    private boolean afterCRAtMark;
    private boolean midLineAtMark;

    public LineNumberReader(Reader in) {
        super(in);
    }

    public LineNumberReader(Reader in, int sz) {
        super(in, sz);
    }

    public void setLineNumber(int lineNumber) {
        this.lineNumber = lineNumber;
    }

    public int getLineNumber() {
        return lineNumber;
    }

    private void endOfInput() {
        if (midLine) {
            lineNumber++;
            midLine = false;
        }
    }

    @Override
    public int read() throws IOException {
        synchronized (lock) {
            int c = super.read();
            if (afterCR) {
                afterCR = false;
                if (c == '\n') {
                    c = super.read();
                }
            }
            switch (c) {
                case '\r':
                    afterCR = true;
                    lineNumber++;
                    midLine = false;
                    return '\n';
                case '\n':
                    lineNumber++;
                    midLine = false;
                    return '\n';
                case -1:
                    endOfInput();
                    return -1;
                default:
                    midLine = true;
                    return c;
            }
        }
    }

    @Override
    public int read(char[] cbuf, int off, int len) throws IOException {
        synchronized (lock) {
            int n = super.read(cbuf, off, len);
            if (n < 0) {
                endOfInput();
                return n;
            }
            for (int i = off; i < off + n; i++) {
                char c = cbuf[i];
                if (afterCR) {
                    afterCR = false;
                    if (c == '\n') {
                        continue;
                    }
                }
                if (c == '\r') {
                    afterCR = true;
                    lineNumber++;
                    midLine = false;
                } else if (c == '\n') {
                    lineNumber++;
                    midLine = false;
                } else {
                    midLine = true;
                }
            }
            return n;
        }
    }

    @Override
    public String readLine() throws IOException {
        synchronized (lock) {
            if (afterCR) {
                afterCR = false;
                super.afterCR = true;
            }
            String line = super.readLine();
            if (line != null) {
                lineNumber++;
                midLine = false;
            } else {
                endOfInput();
            }
            return line;
        }
    }

    @Override
    public long skip(long n) throws IOException {
        synchronized (lock) {
            if (n < 0) {
                throw new IllegalArgumentException("skip() value is negative");
            }
            char[] chunk = new char[(int) Math.min(n, 8192)];
            long left = n;
            while (left > 0) {
                int k = read(chunk, 0, (int) Math.min(left, chunk.length));
                if (k < 0) {
                    break;
                }
                left -= k;
            }
            // A line that ends inside the skipped chars is not counted at a later end of input.
            if (n > 0) {
                midLine = false;
            }
            return n - left;
        }
    }

    @Override
    public void mark(int readAheadLimit) throws IOException {
        super.mark(readAheadLimit);
        lineNumberAtMark = lineNumber;
        afterCRAtMark = afterCR;
        midLineAtMark = midLine;
    }

    @Override
    public void reset() throws IOException {
        super.reset();
        lineNumber = lineNumberAtMark;
        afterCR = afterCRAtMark;
        midLine = midLineAtMark;
    }
}
