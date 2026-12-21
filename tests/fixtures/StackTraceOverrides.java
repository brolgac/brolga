import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;

/**
 * Which overridable methods printing a trace calls, and in what order, for every form of
 * printStackTrace and the uncaught path; and fillInStackTrace overrides.
 */
public class StackTraceOverrides {
    static final PrintStream OUT = System.out;

    static void log(String s) {
        OUT.print("[" + s + "]");
    }

    static class Recording extends RuntimeException {
        final String tag;

        Recording(String tag, Throwable cause) {
            super("m-" + tag, cause);
            this.tag = tag;
        }

        @Override
        public String toString() {
            log("toString:" + tag);
            return super.toString();
        }

        @Override
        public String getMessage() {
            log("getMessage:" + tag);
            return super.getMessage();
        }

        @Override
        public String getLocalizedMessage() {
            log("getLocalizedMessage:" + tag);
            return super.getLocalizedMessage();
        }

        @Override
        public synchronized Throwable getCause() {
            log("getCause:" + tag);
            return super.getCause();
        }

        @Override
        public StackTraceElement[] getStackTrace() {
            log("getStackTrace:" + tag);
            return super.getStackTrace();
        }

        @Override
        public void printStackTrace(PrintStream s) {
            log("printStackTrace(PrintStream):" + tag);
            super.printStackTrace(s);
        }

        @Override
        public void printStackTrace(PrintWriter s) {
            log("printStackTrace(PrintWriter):" + tag);
            super.printStackTrace(s);
        }

        @Override
        public void printStackTrace() {
            log("printStackTrace():" + tag);
            super.printStackTrace();
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            log("fillInStackTrace:" + tag);
            return super.fillInStackTrace();
        }
    }

    static class RecordingStream extends PrintStream {
        RecordingStream(OutputStream out) {
            super(out);
        }

        @Override
        public void println(Object x) {
            log("PrintStream.println(Object)");
            super.println(x);
        }

        @Override
        public void println(String x) {
            log("PrintStream.println(String)");
            super.println(x);
        }

        @Override
        public void print(String x) {
            log("PrintStream.print(String)");
            super.print(x);
        }

        @Override
        public void print(Object x) {
            log("PrintStream.print(Object)");
            super.print(x);
        }

        @Override
        public void println() {
            log("PrintStream.println()");
            super.println();
        }
    }

    static class RecordingWriter extends PrintWriter {
        RecordingWriter(Writer out) {
            super(out);
        }

        @Override
        public void println(Object x) {
            log("PrintWriter.println(Object)");
            super.println(x);
        }

        @Override
        public void println(String x) {
            log("PrintWriter.println(String)");
            super.println(x);
        }

        @Override
        public void print(String x) {
            log("PrintWriter.print(String)");
            super.print(x);
        }

        @Override
        public void print(Object x) {
            log("PrintWriter.print(Object)");
            super.print(x);
        }

        @Override
        public void println() {
            log("PrintWriter.println()");
            super.println();
        }
    }

    /** Skips the capture, as programs do to make exceptions cheap. */
    static class NoTrace extends RuntimeException {
        NoTrace(String message) {
            super(message);
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    /** Captures through super, directly. */
    static class SuperTrace extends RuntimeException {
        SuperTrace(String message) {
            super(message);
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return super.fillInStackTrace();
        }
    }

    static class SuperTraceChild extends SuperTrace {
        SuperTraceChild() {
            super("child");
        }
    }

    /** Captures through super, from a helper method, so the JVM hides fewer frames. */
    static class HelperTrace extends RuntimeException {
        HelperTrace(String message) {
            super(message);
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return helper();
        }

        Throwable helper() {
            return super.fillInStackTrace();
        }
    }

    static void refill(Throwable t) {
        t.fillInStackTrace();
    }

    static Recording make() {
        Recording root = new Recording("root", null);
        Recording mid = new Recording("mid", root);
        Recording top = new Recording("top", mid);
        top.addSuppressed(new Recording("suppressed", null));
        return top;
    }

    static Throwable makeHelperTrace() {
        return new HelperTrace("helper");
    }

    public static void main(String[] args) {
        NoTrace none = new NoTrace("none");
        OUT.println("frames " + none.getStackTrace().length);
        none.printStackTrace(OUT);
        none.setStackTrace(new StackTraceElement[] {new StackTraceElement("Q", "r", "Q.java", 9)});
        none.printStackTrace(OUT);
        new SuperTrace("super").printStackTrace(OUT);
        new SuperTraceChild().printStackTrace(OUT);
        makeHelperTrace().printStackTrace(OUT);
        SuperTrace refilled = new SuperTrace("refilled");
        refill(refilled);
        refilled.printStackTrace(OUT);

        Recording t = make();
        OUT.println(" <- constructors");
        t.printStackTrace(new RecordingStream(new ByteArrayOutputStream()));
        OUT.println(" <- PrintStream");
        StringWriter text = new StringWriter();
        t.printStackTrace(new RecordingWriter(text));
        OUT.println(" <- PrintWriter");
        OUT.print(text);
        PrintStream err = System.err;
        System.setErr(new RecordingStream(new ByteArrayOutputStream()));
        t.printStackTrace();
        System.setErr(err);
        OUT.println(" <- no argument");
        System.setErr(new RecordingStream(OUT));
        throw t;
    }
}
