import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.ConsoleHandler;
import java.util.logging.ErrorManager;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.logging.StreamHandler;

/**
 * {@code java.util.logging}: levels, the logger hierarchy, handlers and {@link SimpleFormatter}.
 * Timestamps come from records with fixed instants, so the output depends only on the time zone,
 * which the test sets. Every formatted record names its source, because the JVM would otherwise
 * infer the caller from the stack. The console format leaves out the time and the source.
 */
public class LoggingBasics {
    private static final String FORMAT = "java.util.logging.SimpleFormatter.format";
    /** Created before {@code main} sets the format property, which the console still follows. */
    private static final Logger EARLY = Logger.getLogger("early");

    static final class Collecting extends Handler {
        final List<String> lines = new ArrayList<>();

        @Override
        public void publish(LogRecord record) {
            if (isLoggable(record)) {
                lines.add(record.getLevel() + " " + record.getLoggerName() + " "
                        + getFormatter().formatMessage(record));
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        void reportManagerFailure() {
            reportError("write", new Exception("original"), ErrorManager.WRITE_FAILURE);
        }
    }

    /** A stream whose chosen operations throw, recording what reaches it. */
    static final class Sink extends OutputStream {
        final StringBuilder log = new StringBuilder();
        final String failing;

        Sink(String failing) {
            this.failing = failing;
        }

        private void record(String operation, String text) {
            log.append(operation).append(text).append(' ');
            if (failing.equals(operation)) {
                throw new IllegalStateException(operation);
            }
        }

        @Override
        public void write(int b) {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) {
            record("write", "<" + new String(b, off, len).replace("\n", "$") + ">");
        }

        @Override
        public void flush() {
            record("flush", "");
        }

        @Override
        public void close() {
            record("close", "");
        }
    }

    /** A formatter whose chosen method throws or returns null. */
    static final class Failing extends Formatter {
        final String failing;

        Failing(String failing) {
            this.failing = failing;
        }

        private String answer(String method, String text) {
            if (failing.equals(method)) {
                throw new IllegalStateException(method);
            }
            return failing.equals(method + " null") ? null : text;
        }

        @Override
        public String format(LogRecord record) {
            return answer("format", record.getMessage() + ";");
        }

        @Override
        public String getHead(Handler handler) {
            return answer("head", "H|");
        }

        @Override
        public String getTail(Handler handler) {
            return answer("tail", "|T");
        }
    }

    static final class Reports extends ErrorManager {
        @Override
        public synchronized void error(String message, Exception failure, int code) {
            System.out.println("  report " + code + " " + message + " " + failure.getClass().getName());
        }
    }

    static void attempt(String label, Runnable step) {
        try {
            step.run();
            System.out.println(label + " ok");
        } catch (RuntimeException e) {
            System.out.println(label + " threw " + e.getClass().getName());
        }
    }

    /** A handler reports a failure to its error manager and never throws it at the logging call. */
    static void handlerFailures() {
        Collecting brokenManager = new Collecting();
        brokenManager.setErrorManager(new ErrorManager() {
            @Override
            public void error(String message, Exception failure, int code) {
                throw new IllegalStateException("manager failed");
            }
        });
        PrintStream originalErr = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            System.setErr(new PrintStream(captured));
            brokenManager.reportManagerFailure();
        } finally {
            System.setErr(originalErr);
        }
        String managerOutput = captured.toString();
        System.out.println("manager failure logged " + managerOutput.startsWith("Handler.reportError caught:")
                + " " + managerOutput.contains("IllegalStateException: manager failed"));
        String[] formatting = {"", "format", "format null", "head", "head null", "tail", "tail null"};
        String[] writing = {"write", "flush", "close"};
        for (int i = 0; i < formatting.length + writing.length; i++) {
            String failing = i < formatting.length ? formatting[i] : writing[i - formatting.length];
            Sink sink = new Sink(failing);
            StreamHandler handler = new StreamHandler(sink, new Failing(failing));
            handler.setErrorManager(new Reports());
            System.out.println("== failing " + failing);
            attempt("publish a", () -> handler.publish(new LogRecord(Level.INFO, "a")));
            attempt("publish b", () -> handler.publish(new LogRecord(Level.INFO, "b")));
            attempt("flush", handler::flush);
            attempt("close", handler::close);
            attempt("close again", handler::close);
            attempt("publish after", () -> handler.publish(new LogRecord(Level.INFO, "c")));
            System.out.println("  " + sink.log + handler.isLoggable(new LogRecord(Level.INFO, "d")));
        }
        StreamHandler handler = new StreamHandler();
        attempt("set null manager", () -> handler.setErrorManager(null));
        System.out.println(handler.getErrorManager().getClass().getName());
        System.out.println(ErrorManager.GENERIC_FAILURE + " " + ErrorManager.WRITE_FAILURE + " " + ErrorManager.FLUSH_FAILURE
                + " " + ErrorManager.CLOSE_FAILURE + " " + ErrorManager.OPEN_FAILURE + " " + ErrorManager.FORMAT_FAILURE);
    }

    /** A time takes a width and the '-' flag. Any other layout makes the formatter use the default. */
    private static void timeLayouts() {
        String[] formats = {
            "%1$10tY|%5$s", "%1$-10tY|%5$s", "%1$1tY|%5$s", "%1$-8tb|%4$-8s|%5$s", "%1$12TB|%5$s", "%1$tY %<6tm|%5$s",
            "%1$#tY|%5$s", "%1$.2tY|%5$s", "%1$010tY|%5$s", "%1$-tY|%5$s", "%0$s|%5$s",
        };
        String before = System.getProperty(FORMAT);
        for (String format : formats) {
            System.setProperty(FORMAT, format);
            LogRecord record = new LogRecord(Level.INFO, "hi");
            record.setMillis(1720000000999L);
            record.setLoggerName("layout");
            record.setSourceClassName("Source");
            System.out.println(format + " => " + new SimpleFormatter().format(record));
        }
        System.setProperty(FORMAT, before);
    }

    private static void nullLevelsAndParameters() {
        try {
            new LogRecord(null, "m");
            System.out.println("null level accepted");
        } catch (NullPointerException e) {
            System.out.println("null level: NPE");
        }
        LogRecord record = new LogRecord(Level.INFO, "{0,number} and {1}");
        try {
            record.setLevel(null);
            System.out.println("null level accepted");
        } catch (NullPointerException e) {
            System.out.println("setLevel null: NPE, still " + record.getLevel());
        }
        Object[] parameters = {null, null};
        record.setParameters(parameters);
        System.out.println(new SimpleFormatter().formatMessage(record));
        System.out.println("parameters kept: " + (record.getParameters()[0] == null) + " " + (parameters[1] == null));
    }

    public static void main(String[] args) {
        SimpleFormatter defaultFormat = new SimpleFormatter();
        System.setProperty(FORMAT, "%1$tY-%1$tm-%1$td %1$tH:%1$tM:%1$tS.%1$tL %1$tz | %1$tA %1$ta"
                + " %1$tB %1$tb %1$th | %1$tC %1$ty %1$tj %1$te %1$tk %1$tl %1$tI %1$tp %1$Tp"
                + " | %1$tR %1$tT %1$tr %1$tD %1$tF | %1$ts %1$tQ %1$tN | %1$TB %<tY %4$s %5$s%n");
        SimpleFormatter conversions = new SimpleFormatter();
        System.setProperty(FORMAT, "%1$tQ %5$s %2$q");
        SimpleFormatter invalid = new SimpleFormatter();
        System.setProperty(FORMAT, "[%4$s] %3$s: %5$s%6$s%n");

        long[] instants = {
            0L, 1700000000123L, 1720000000999L, 1709251199000L, 1710064800000L, 1730624400000L,
            -315619200000L, 253402300799999L, 951782400000L, 1704067200000L,
        };
        for (long millis : instants) {
            LogRecord record = new LogRecord(Level.INFO, "at {0}");
            record.setMillis(millis);
            record.setParameters(new Object[] {"instant"});
            record.setLoggerName("fixed");
            record.setSourceClassName("Source");
            record.setSourceMethodName("method");
            System.out.print(defaultFormat.format(record));
            System.out.print(conversions.format(record));
            System.out.print(invalid.format(record));
        }

        LogRecord noSource = new LogRecord(Level.FINE, "no source");
        noSource.setMillis(1720000000999L);
        noSource.setLoggerName("named.logger");
        noSource.setSourceClassName(null);
        System.out.print(defaultFormat.format(noSource));
        LogRecord classOnly = new LogRecord(Level.SEVERE, "class only");
        classOnly.setMillis(1720000000999L);
        classOnly.setSourceClassName("OnlyClass");
        classOnly.setSourceMethodName(null);
        RuntimeException failure = new IllegalStateException("bad", new RuntimeException("root"));
        failure.addSuppressed(new UnsupportedOperationException("also"));
        classOnly.setThrown(failure);
        System.out.print(defaultFormat.format(classOnly));

        Formatter messages = new SimpleFormatter();
        String[][] patterns = {
            {"hi {0} and {1} {2}", "x", "42"}, {"no params {0}"}, {"quote '{0}' it''s {0}", "P"},
            {"plain text", "unused"}, {"high {4} only", "a", "b", "c", "d", "e"}, {"{1}{0}", "a", "b"},
        };
        for (String[] pattern : patterns) {
            LogRecord record = new LogRecord(Level.INFO, pattern[0]);
            if (pattern.length > 1) {
                Object[] params = new Object[pattern.length - 1];
                System.arraycopy(pattern, 1, params, 0, params.length);
                record.setParameters(params);
            }
            System.out.println(messages.formatMessage(record));
        }

        for (String name : new String[] {"INFO", "800", "FINEST", "OFF", "ALL", "info", "bogus", "123"}) {
            try {
                Level level = Level.parse(name);
                System.out.println(name + " -> " + level + " " + level.intValue() + " " + level.getName()
                        + " " + level.getLocalizedName());
            } catch (IllegalArgumentException e) {
                System.out.println(name + " -> " + e.getMessage());
            }
        }
        System.out.println(Level.INFO.equals(Level.parse("800")) + " " + (Level.INFO.hashCode() == 800)
                + " " + Level.WARNING.equals(Level.INFO));

        EARLY.warning("logger made before the format was set");

        Logger root = Logger.getLogger("");
        Handler console = root.getHandlers()[0];
        System.out.println("root: " + root.getLevel() + " " + root.getParent() + " "
                + root.getHandlers().length + " " + (console instanceof ConsoleHandler) + " "
                + console.getLevel() + " " + (console.getFormatter() instanceof SimpleFormatter));
        Logger child = Logger.getLogger("app.service.Child");
        System.out.println("child: parent is root " + (child.getParent() == root) + ", level "
                + child.getLevel() + ", handlers " + child.getHandlers().length + ", same "
                + (Logger.getLogger("app.service.Child") == child));
        Logger app = Logger.getLogger("app");
        System.out.println("after app: child's parent " + child.getParent().getName());
        Logger service = Logger.getLogger("app.service");
        System.out.println("after app.service: child's parent " + child.getParent().getName()
                + ", service's parent " + service.getParent().getName());
        Logger global = Logger.getGlobal();
        System.out.println("global: " + global.getName() + " " + Logger.GLOBAL_LOGGER_NAME + " parent root "
                + (global.getParent() == root) + " same " + (global == Logger.getLogger("global")));
        Logger anonymous = Logger.getAnonymousLogger();
        System.out.println("anonymous: " + anonymous.getName() + " parent root " + (anonymous.getParent() == root)
                + " fresh " + (anonymous != Logger.getAnonymousLogger()));

        System.out.println(child.isLoggable(Level.INFO) + " " + child.isLoggable(Level.FINE));
        app.setLevel(Level.FINE);
        System.out.println(child.isLoggable(Level.FINE) + " " + child.isLoggable(Level.FINER) + " " + app.getLevel());
        service.setLevel(Level.OFF);
        System.out.println(child.isLoggable(Level.SEVERE) + " " + app.isLoggable(Level.FINE));
        service.setLevel(null);

        Collecting collecting = new Collecting();
        collecting.setFormatter(new SimpleFormatter());
        app.addHandler(collecting);
        child.info("info from child");
        child.fine("fine from child");
        child.finer("finer from child");
        child.log(Level.WARNING, "warning {0} {1}", new Object[] {"with", 2});
        child.log(Level.SEVERE, "severe {0}", "one");
        child.log(Level.CONFIG, () -> "supplied config");
        child.severe(() -> "supplied severe");
        child.log(Level.FINEST, () -> {
            throw new AssertionError("the supplier of a record below the level runs");
        });
        child.logp(Level.INFO, "Explicit", "source", "logp message");
        child.log(Level.WARNING, "with thrown", new IllegalArgumentException("thrown here"));
        child.throwing("Explicit", "thrower", new RuntimeException("not loggable at FINE"));
        collecting.setLevel(Level.WARNING);
        child.info("below the handler's level");
        child.warning("at the handler's level");
        app.setUseParentHandlers(false);
        child.warning("only to app's handlers");
        app.setUseParentHandlers(true);
        app.removeHandler(collecting);
        child.warning("after removal");
        for (String line : collecting.lines) {
            System.out.println("collected: " + line);
        }

        Logger traced = Logger.getLogger("traced");
        traced.setUseParentHandlers(false);
        traced.setLevel(Level.FINER);
        Collecting tracing = new Collecting();
        tracing.setFormatter(new SimpleFormatter());
        traced.addHandler(tracing);
        traced.entering("Traced", "plain");
        traced.entering("Traced", "one", "argument");
        traced.entering("Traced", "many", new Object[] {"a", 2, null});
        traced.entering("Traced", "none", new Object[0]);
        traced.entering("Traced", "nullArray", (Object[]) null);
        traced.exiting("Traced", "plain");
        traced.exiting("Traced", "result", 42);
        traced.throwing("Traced", "thrower", new RuntimeException("logged at FINER"));
        traced.setFilter(record -> !record.getMessage().contains("skip"));
        traced.info("kept by the logger's filter");
        traced.info("skip: dropped by the logger's filter");
        System.out.println("logger filter set: " + (traced.getFilter() != null));
        traced.setFilter(null);
        tracing.setFilter(record -> record.getLevel() == Level.WARNING);
        traced.info("dropped by the handler's filter");
        traced.warning("kept by the handler's filter");
        for (String line : tracing.lines) {
            System.out.println("traced: " + line);
        }

        global.info("global info");
        anonymous.warning("anonymous warning");
        Logger.getLogger("quiet").fine("not shown");
        root.setLevel(Level.ALL);
        Logger.getLogger("quiet").fine("console handler drops FINE");
        console.setLevel(Level.ALL);
        Logger.getLogger("quiet").finest("console shows FINEST now");
        handlerFailures();
        timeLayouts();
        nullLevelsAndParameters();
        System.setProperty(FORMAT, "%5$s");
        SimpleFormatter callbackFormatter = new SimpleFormatter();
        LogRecord callbackRecord = new LogRecord(Level.INFO, "initial");
        callbackRecord.setSourceClassName("Callback");
        callbackRecord.setThrown(new RuntimeException() {
            @Override
            public void printStackTrace(java.io.PrintWriter out) {
                callbackRecord.setMessage("changed");
                out.print("trace");
            }
        });
        System.out.println("callback message: " + callbackFormatter.format(callbackRecord)
                + " " + callbackRecord.getMessage());
        System.out.println("done");
    }
}
