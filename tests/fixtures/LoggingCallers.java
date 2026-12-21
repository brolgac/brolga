import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.logging.StreamHandler;

// The source class and method a log record infers when a call does not name them: direct calls,
// a program's own wrapper, a lambda, a constructor, a class initializer, nested classes, a Logger
// subclass with and without an override of log(LogRecord), System.Logger, a record the program
// builds, and records read outside a logging call. A source the call names, even null, is kept.
// SimpleFormatter prints the inferred source as %2$s.
public class LoggingCallers {
    static final Logger LOG = Logger.getLogger("callers");

    static class Capture extends Handler {
        @Override
        public void publish(LogRecord r) {
            System.out.println(r.getMessage() + " -> " + r.getSourceClassName() + " | " + r.getSourceMethodName());
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }

    static class Overriding extends Logger {
        Overriding() {
            super("overriding", null);
        }

        void say(String message) {
            info(message);
        }

        @Override
        public void log(LogRecord record) {
            super.log(record);
        }
    }

    static class Inner {
        Inner() {
            LOG.info("constructor");
        }

        void run() {
            LOG.info("inner method");
            Runnable r = () -> LOG.info("lambda body");
            r.run();
        }
    }

    static class Init {
        static {
            LOG.info("class initializer");
        }

        static void touch() {
        }
    }

    static void wrapper(String message) {
        LOG.info(message);
    }

    static Logger captured(Logger logger) {
        logger.setUseParentHandlers(false);
        logger.addHandler(new Capture());
        return logger;
    }

    public static void main(String[] args) {
        captured(LOG);
        LOG.info("direct");
        LOG.log(Level.WARNING, "log with a level");
        LOG.info(() -> "supplier");
        LOG.log(Level.INFO, "with thrown", new RuntimeException());
        LOG.log(Level.INFO, "with a parameter {0}", 1);
        wrapper("wrapped");
        new Inner().run();
        Init.touch();
        LOG.logp(Level.INFO, "Given", "given", "logp");
        LOG.logp(Level.INFO, null, null, "logp with nulls");
        LOG.setLevel(Level.FINER);
        LOG.entering("Entered", "method");
        LOG.log(new LogRecord(Level.INFO, "a record the program built"));
        LogRecord classOnly = new LogRecord(Level.INFO, "class set");
        classOnly.setSourceClassName("Set");
        LOG.log(classOnly);
        LogRecord nulled = new LogRecord(Level.INFO, "set to null");
        nulled.setSourceMethodName(null);
        LOG.log(nulled);

        LogRecord loose = new LogRecord(Level.INFO, "loose");
        System.out.println("read outside a call -> " + loose.getSourceClassName() + " | " + loose.getSourceMethodName());
        LogRecord methodFirst = new LogRecord(Level.INFO, "method first");
        System.out.println("method read first -> " + methodFirst.getSourceMethodName() + " | " + methodFirst.getSourceClassName());
        LogRecord inLambda = new LogRecord(Level.INFO, "in a lambda");
        Supplier<String> read = () -> inLambda.getSourceClassName() + " | " + inLambda.getSourceMethodName();
        System.out.println("read in a lambda -> " + read.get());

        Logger keeping = Logger.getLogger("keeping");
        keeping.setUseParentHandlers(false);
        List<LogRecord> kept = new ArrayList<>();
        keeping.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                kept.add(r);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        keeping.info("kept");
        System.out.println("kept and read after the call -> " + kept.get(0).getSourceClassName() + " | "
                + kept.get(0).getSourceMethodName());

        Overriding overriding = (Overriding) captured(new Overriding());
        overriding.say("subclass method");
        overriding.info("subclass, called directly");
        Logger anonymous = captured(new Logger("anonymous", null) {
        });
        anonymous.info("anonymous subclass");

        System.getLogger("callers").log(System.Logger.Level.INFO, "System.Logger");

        System.setProperty("java.util.logging.SimpleFormatter.format", "%2$s: %5$s%n");
        Logger formatted = Logger.getLogger("formatted");
        formatted.setUseParentHandlers(false);
        StreamHandler out = new StreamHandler(System.out, new SimpleFormatter());
        formatted.addHandler(out);
        formatted.info("formatted");
        wrapperFormatted(formatted);
        out.flush();
    }

    static void wrapperFormatted(Logger logger) {
        logger.warning("formatted in a helper");
    }
}
