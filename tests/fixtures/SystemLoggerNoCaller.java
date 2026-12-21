import java.util.ResourceBundle;

/**
 * Every frame that logs belongs to a {@code System.Logger}, so the record has no source and the
 * default format prints the logger's name in its place.
 */
public class SystemLoggerNoCaller implements System.Logger {
    @Override
    public String getName() {
        return "all";
    }

    @Override
    public boolean isLoggable(Level level) {
        return true;
    }

    @Override
    public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
    }

    @Override
    public void log(Level level, ResourceBundle bundle, String format, Object... params) {
    }

    public static void main(String[] args) {
        System.setProperty("java.util.logging.SimpleFormatter.format", "[%2$s|%4$s] %5$s%n");
        System.getLogger("no.caller").log(Level.INFO, "from a logger's main");
    }
}
