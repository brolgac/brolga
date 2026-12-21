import static java.lang.System.Logger.Level.DEBUG;
import static java.lang.System.Logger.Level.ERROR;
import static java.lang.System.Logger.Level.INFO;
import static java.lang.System.Logger.Level.TRACE;
import static java.lang.System.Logger.Level.WARNING;

import java.util.Arrays;
import java.util.List;
import java.util.ResourceBundle;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * {@code System.Logger} over {@code java.util.logging}: the level mapping, what each {@code log}
 * method puts in the record, the default methods of a program's own logger, and the caller a
 * record names as its source. Records print through a handler that leaves out the time.
 */
public class SystemLogger {
    static final class Print extends Handler {
        LogRecord last;

        @Override
        public void publish(LogRecord r) {
            last = r;
            System.out.println("  " + r.getLevel() + " " + r.getLoggerName() + " ["
                    + r.getMessage() + "] " + Arrays.toString(r.getParameters()) + " "
                    + r.getThrown() + " @" + r.getSourceClassName() + "#" + r.getSourceMethodName());
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }

    /** Prints only the source, or what a mode asks of the record's source methods. */
    static final class Source extends Handler {
        int mode;
        LogRecord last;

        @Override
        public void publish(LogRecord r) {
            last = r;
            if (mode == 1) {
                r.setSourceClassName("Named");
            } else if (mode == 2) {
                r.setSourceMethodName("named");
            } else if (mode == 3) {
                r.setSourceClassName(null);
            } else if (mode == 4) {
                return;
            }
            String method = r.getSourceMethodName();
            System.out.println("  " + r.getMessage() + " @" + r.getSourceClassName() + "#" + method);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }

    /** A field logger, obtained by a class initializer that also logs. */
    static final class Holder {
        static final System.Logger LOG = System.getLogger("source");

        static {
            LOG.log(INFO, "static initializer");
        }

        Holder() {
            LOG.log(INFO, "constructor");
        }

        void instance() {
            LOG.log(INFO, "instance method");
        }
    }

    /** A program's own logger that forwards to the platform's. */
    static class Forwarding implements System.Logger {
        final System.Logger to = System.getLogger("source");

        @Override
        public String getName() {
            to.log(INFO, "from getName of a logger");
            return "forwarding";
        }

        @Override
        public boolean isLoggable(Level level) {
            return to.isLoggable(level);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
            to.log(level, bundle, msg, thrown);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            to.log(level, bundle, format, params);
        }

        void helper() {
            Runnable r = () -> to.log(INFO, "lambda inside a logger");
            r.run();
        }

        static void shortcut(System.Logger to) {
            to.log(INFO, "static method of a logger");
        }

        static final class Nested {
            static void log(System.Logger to) {
                to.log(INFO, "class nested in a logger");
            }
        }
    }

    static final class Subclass extends Forwarding {
        static void go(System.Logger to) {
            to.log(INFO, "subclass of a logger");
        }
    }

    interface Extended extends System.Logger {
        static void go(System.Logger to) {
            to.log(INFO, "static method of a logger interface");
        }
    }

    static final class Facade {
        static void warn(String message) {
            Holder.LOG.log(WARNING, message);
        }
    }

    /** Records what the default methods call. */
    static final class Recording implements System.Logger {
        boolean enabled;

        @Override
        public String getName() {
            return "recording";
        }

        @Override
        public boolean isLoggable(Level level) {
            System.out.println("    isLoggable " + level);
            return enabled;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
            System.out.println("    thrown form " + level + " " + (bundle == null) + " " + msg + " "
                    + thrown);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            System.out.println("    params form " + level + " " + (bundle == null) + " " + format
                    + " " + Arrays.toString(params));
        }
    }

    static void attempt(String label, Runnable action) {
        System.out.println(" " + label);
        try {
            action.run();
        } catch (NullPointerException | IllegalStateException e) {
            System.out.println("  threw " + e.getClass().getSimpleName());
        }
    }

    static void defaultMethods(System.Logger.Level level) {
        Recording log = new Recording();
        for (boolean enabled : new boolean[] {false, true}) {
            log.enabled = enabled;
            System.out.println("defaults, level " + level + ", enabled " + enabled);
            attempt("message", () -> log.log(level, "m"));
            attempt("supplier", () -> log.log(level, () -> "s"));
            attempt("object", () -> log.log(level, (Object) 4));
            attempt("message and thrown", () -> log.log(level, "m", new IllegalStateException("t")));
            attempt("supplier and thrown",
                    () -> log.log(level, () -> "s", new IllegalStateException("t")));
            attempt("parameters", () -> log.log(level, "m {0}", 1, 2));
        }
        attempt("null supplier", () -> log.log(level, (Supplier<String>) null));
        attempt("null supplier and thrown", () -> log.log(level, (Supplier<String>) null, null));
        attempt("null object", () -> log.log(level, (Object) null));
    }

    static void levels() {
        System.out.println("levels");
        for (System.Logger.Level level : System.Logger.Level.values()) {
            System.out.println("  " + level + " " + level.getName() + " " + level.getSeverity());
        }
        System.Logger log = System.getLogger("levels.child");
        Logger backing = Logger.getLogger("levels");
        Level[] settings = {null, Level.ALL, Level.FINEST, Level.FINER, Level.FINE, Level.CONFIG,
                Level.INFO, Level.WARNING, Level.SEVERE, Level.OFF};
        for (Level setting : settings) {
            backing.setLevel(setting);
            StringBuilder line = new StringBuilder("  parent " + setting + ":");
            for (System.Logger.Level level : System.Logger.Level.values()) {
                if (log.isLoggable(level)) {
                    line.append(' ').append(level);
                }
            }
            System.out.println(line);
        }
        backing.setLevel(null);
    }

    static void records() {
        System.out.println("records");
        System.Logger log = System.getLogger("records");
        Logger backing = Logger.getLogger("records");
        backing.setUseParentHandlers(false);
        Print print = new Print();
        backing.addHandler(print);
        backing.setLevel(Level.ALL);
        for (System.Logger.Level level : System.Logger.Level.values()) {
            attempt("at " + level, () -> log.log(level, "m"));
        }
        backing.setLevel(null);
        attempt("null message", () -> log.log(INFO, (String) null));
        attempt("object", () -> log.log(INFO, (Object) Integer.valueOf(7)));
        attempt("supplier", () -> log.log(INFO, () -> "supplied {0}"));
        attempt("supplier of null", () -> log.log(INFO, () -> null));
        attempt("supplier below the level",
                () -> log.log(DEBUG, () -> "never " + failIfCalled()));
        attempt("object below the level", () -> log.log(TRACE, new Object() {
            @Override
            public String toString() {
                return "never " + failIfCalled();
            }
        }));
        attempt("supplier and thrown",
                () -> log.log(WARNING, () -> "sup", new IllegalStateException("boom")));
        attempt("message and thrown",
                () -> log.log(ERROR, "str {0}", new IllegalStateException("boom")));
        attempt("null thrown", () -> log.log(ERROR, "str", (Throwable) null));
        attempt("parameters", () -> log.log(INFO, "a={0} b={1}", 1000000, "two"));
        attempt("no parameters", () -> log.log(INFO, "a={0}", new Object[0]));
        attempt("null parameters", () -> log.log(INFO, "a={0}", (Object[]) null));
        attempt("null format", () -> log.log(INFO, (String) null, 1, 2));
        attempt("throwable as second parameter",
                () -> log.log(INFO, "a={0}", "x", new IllegalStateException("e")));
        // A bare null: this library has no ResourceBundle class for a cast to name.
        attempt("null bundle, thrown form",
                () -> log.log(INFO, null, "k", new IllegalStateException("e")));
        attempt("null bundle, parameter form",
                () -> log.log(INFO, null, "k {0}", new Object[] {5}));

        attempt("null level, message", () -> log.log(null, "m"));
        attempt("null level, supplier", () -> log.log(null, () -> "m"));
        attempt("null level, object", () -> log.log(null, (Object) "m"));
        attempt("null level, parameters", () -> log.log(null, "m", 1));
        attempt("null level, thrown", () -> log.log(null, "m", new IllegalStateException()));
        attempt("null level, isLoggable", () -> log.isLoggable(null));
        attempt("null name", () -> System.getLogger(null));

        backing.setFilter(r -> false);
        attempt("filtered", () -> {
            System.out.println("  isLoggable " + log.isLoggable(INFO));
            log.log(INFO, () -> {
                System.out.println("  supplier runs before the filter");
                return "dropped";
            });
        });
        backing.setFilter(null);

        System.Logger again = System.getLogger("records");
        System.out.println(" identity " + log.getName() + " " + log.equals(again) + " "
                + (log.hashCode() == again.hashCode()) + " "
                + log.equals(System.getLogger("other")) + " ["
                + System.getLogger("").getName() + "]");
    }

    static String failIfCalled() {
        throw new IllegalStateException("evaluated below the level");
    }

    static void sources() {
        System.out.println("sources");
        Logger backing = Logger.getLogger("source");
        backing.setUseParentHandlers(false);
        Source source = new Source();
        backing.addHandler(source);

        new Holder().instance();
        System.Logger log = Holder.LOG;
        Forwarding forwarding = new Forwarding();
        forwarding.log(INFO, "through a forwarding logger");
        forwarding.log(INFO, "forwarded parameters {0}", 1);
        forwarding.log(INFO, "forwarded thrown", new IllegalStateException());
        forwarding.log(INFO, () -> "forwarded supplier");
        forwarding.getName();
        forwarding.helper();
        Forwarding.shortcut(log);
        Forwarding.Nested.log(log);
        Subclass.go(log);
        Extended.go(log);
        Facade.warn("facade");
        BiConsumer<System.Logger.Level, String> reference = log::log;
        reference.accept(INFO, "method reference");
        Runnable lambda = () -> log.log(INFO, "lambda");
        lambda.run();
        new Object() {
            {
                log.log(INFO, "instance initializer");
            }
        };
        List.of("reference to a facade").forEach(Facade::warn);
        log.log(INFO, () -> {
            log.log(INFO, "logged inside a supplier");
            return "the supplier's own record";
        });
        log.log(INFO, new Object() {
            @Override
            public String toString() {
                log.log(INFO, "logged inside toString");
                return "the object's own record";
            }
        });

        for (int mode = 1; mode <= 3; mode++) {
            source.mode = mode;
            log.log(INFO, "after setting a source name, mode " + mode);
        }
        source.mode = 0;
        log.log(INFO, "asked during the call");
        System.out.println("  asked again later @" + source.last.getSourceClassName() + "#"
                + source.last.getSourceMethodName());
        source.mode = 4;
        log.log(INFO, "not asked during the call");
        System.out.println("  first asked later @" + source.last.getSourceClassName() + "#"
                + source.last.getSourceMethodName());
        source.mode = 0;

        Handler failing = new Handler() {
            @Override
            public void publish(LogRecord r) {
                throw new IllegalStateException();
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        backing.addHandler(failing);
        attempt("handler that throws", () -> log.log(INFO, "reaches the handler before it"));
        backing.removeHandler(failing);
    }

    /** The root logger's console handler, whose format leaves out the time. */
    static void console() {
        System.Logger log = System.getLogger(SystemLogger.class.getName());
        log.log(INFO, "count {0} of {1}", 1234567, 2.5);
        log.log(DEBUG, "below the root level");
        log.log(WARNING, "it''s {0} '{1}' {2}", "x", "y");
        log.log(WARNING, "braces {} without a number", "x");
        log.log(ERROR, "failed", new IllegalStateException("bad", new RuntimeException("root")));
        log.log(INFO, () -> "supplied, not a pattern {0}");
        System.getLogger("").log(INFO, "root");
    }

    public static void main(String[] args) {
        // Set before any logger exists, because the console handler reads it when it is created.
        System.setProperty("java.util.logging.SimpleFormatter.format",
                "[%2$s|%3$s|%4$s] %5$s%6$s%n");
        console();
        levels();
        records();
        defaultMethods(INFO);
        defaultMethods(null);
        sources();
    }
}
