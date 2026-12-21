import java.util.ListResourceBundle;
import java.util.ResourceBundle;
import java.util.function.Supplier;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * System.Logger messages as keys of a resource bundle: the logger's own bundle from
 * System.getLogger(String, ResourceBundle), a bundle passed with one call, and a key the bundle
 * lacks. A handler prints what the formatter makes of each record.
 */
public class ResourceBundleLogging {
    public static class Messages extends ListResourceBundle {
        @Override
        protected Object[][] getContents() {
            return new Object[][] {{"hello", "Bonjour {0}"}, {"bye", "Au revoir"}, {"count", "{0} sur {1}"}};
        }
    }

    public static class Other extends ListResourceBundle {
        @Override
        protected Object[][] getContents() {
            return new Object[][] {{"hello", "Hallo {0}"}};
        }
    }

    static final class Print extends Handler {
        private final Formatter formatter = new Formatter() {
            @Override
            public String format(LogRecord record) {
                return formatMessage(record);
            }
        };

        @Override
        public void publish(LogRecord r) {
            ResourceBundle bundle = r.getResourceBundle();
            String which = bundle == null ? "none" : bundle.getClass().getSimpleName();
            System.out.println("  " + r.getLevel() + " " + r.getLoggerName() + " bundle=" + which
                    + " raw=" + r.getMessage() + " -> " + formatter.format(r));
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }

    public static void main(String[] args) {
        for (String name : new String[] {"rb", "plain"}) {
            Logger jul = Logger.getLogger(name);
            jul.setUseParentHandlers(false);
            jul.addHandler(new Print());
        }
        ResourceBundle messages = new Messages();
        ResourceBundle other = new Other();
        System.Logger rb = System.getLogger("rb", messages);
        System.out.println("localized logger:");
        rb.log(System.Logger.Level.INFO, "hello", "Max");
        rb.log(System.Logger.Level.INFO, "bye");
        rb.log(System.Logger.Level.WARNING, "count", 3, 4);
        rb.log(System.Logger.Level.INFO, "not a key {0}", "x");
        rb.log(System.Logger.Level.ERROR, "bye", new IllegalStateException("boom"));
        rb.log(System.Logger.Level.INFO, (Supplier<String>) () -> "hello");
        rb.log(System.Logger.Level.INFO, (Object) "bye");
        rb.log(System.Logger.Level.INFO, other, "hello", "Ada");
        rb.log(System.Logger.Level.INFO, (ResourceBundle) null, "hello", "Null");
        rb.log(System.Logger.Level.DEBUG, "hello", "hidden");
        System.out.println("plain logger:");
        System.Logger plain = System.getLogger("plain");
        plain.log(System.Logger.Level.INFO, "hello", "Max");
        plain.log(System.Logger.Level.INFO, messages, "hello", "Bob");
        plain.log(System.Logger.Level.INFO, messages, "bye", (Throwable) null);
        System.out.println("same name, two loggers equal=" + rb.equals(System.getLogger("rb", messages))
                + " plain equal=" + rb.equals(plain) + " name=" + rb.getName());
        try {
            System.getLogger("rb", null);
        } catch (NullPointerException e) {
            System.out.println("null bundle NPE");
        }
    }
}
