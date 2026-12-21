package java.util.logging;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Writes formatted records to an output stream, in UTF-8, after the formatter's head. */
public class StreamHandler extends Handler {
    private Writer writer;
    private boolean wroteHead;

    public StreamHandler() {
        setLevel(Level.INFO);
        setFormatter(new SimpleFormatter());
    }

    public StreamHandler(OutputStream out, Formatter formatter) {
        setLevel(Level.INFO);
        setFormatter(formatter);
        setOutputStream(out);
    }

    /** Switches to {@code out}, first writing the tail to the current stream and closing it. */
    protected synchronized void setOutputStream(OutputStream out) throws SecurityException {
        Objects.requireNonNull(out);
        closeWriter();
        writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        wroteHead = false;
    }

    @Override
    public synchronized void publish(LogRecord record) {
        if (!isLoggable(record)) {
            return;
        }
        String message;
        try {
            message = getFormatter().format(record);
        } catch (Exception e) {
            reportError(null, e, ErrorManager.FORMAT_FAILURE);
            return;
        }
        try {
            if (!wroteHead) {
                writer.write(getFormatter().getHead(this));
                wroteHead = true;
            }
            writer.write(message);
        } catch (Exception e) {
            reportError(null, e, ErrorManager.WRITE_FAILURE);
        }
    }

    @Override
    public boolean isLoggable(LogRecord record) {
        return writer != null && record != null && super.isLoggable(record);
    }

    @Override
    public synchronized void flush() {
        if (writer != null) {
            try {
                writer.flush();
            } catch (Exception e) {
                reportError(null, e, ErrorManager.FLUSH_FAILURE);
            }
        }
    }

    @Override
    public synchronized void close() throws SecurityException {
        closeWriter();
    }

    /** Writes the head if nothing was written, then the tail, and closes the stream. */
    private void closeWriter() {
        if (writer == null) {
            return;
        }
        try {
            if (!wroteHead) {
                writer.write(getFormatter().getHead(this));
            }
            writer.write(getFormatter().getTail(this));
            writer.flush();
            writer.close();
        } catch (Exception e) {
            reportError(null, e, ErrorManager.CLOSE_FAILURE);
        }
        writer = null;
    }
}
