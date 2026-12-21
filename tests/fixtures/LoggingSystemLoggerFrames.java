import java.util.ResourceBundle;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

// A record's source skips every frame of a class that implements System.Logger once the Logger
// frames are passed: the program's own System.Logger class, a lambda in it, its subclass, and an
// adapter that logs through java.util.logging directly. A nested class of such a class is not one.
public class LoggingSystemLoggerFrames implements System.Logger {
    static final Logger LOG = Logger.getLogger("frames");

    static class Capture extends Handler {
        @Override public void publish(LogRecord r) {
            System.out.println(r.getMessage() + " -> " + r.getSourceClassName() + " | " + r.getSourceMethodName());
        }
        @Override public void flush() {}
        @Override public void close() {}
    }

    static class Sub extends LoggingSystemLoggerFrames {
        void run() { LOG.info("subclass method"); }
    }

    static class Nested {
        void run() { LOG.info("nested class of a System.Logger"); }
    }

    static class Adapter implements System.Logger {
        public String getName() { return "adapter"; }
        public boolean isLoggable(Level level) { return true; }
        public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) { LOG.info(msg); }
        public void log(Level level, ResourceBundle bundle, String format, Object... params) { LOG.info(format); }
    }

    static void plain() {
        new Adapter().log(Level.INFO, "through an adapter");
    }

    public String getName() { return "frames"; }
    public boolean isLoggable(Level level) { return true; }
    public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {}
    public void log(Level level, ResourceBundle bundle, String format, Object... params) {}

    public static void main(String[] args) {
        LOG.setUseParentHandlers(false);
        LOG.addHandler(new Capture());
        LOG.info("main of a System.Logger");
        Runnable r = () -> LOG.info("lambda in a System.Logger");
        r.run();
        new Sub().run();
        new Nested().run();
        plain();
        System.getLogger("frames").log(Level.INFO, "System.getLogger in a System.Logger");
    }
}
