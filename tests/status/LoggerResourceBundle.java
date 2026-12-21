import java.util.logging.Logger;

/** A {@code java.util.logging} logger bound to a resource bundle by name. */
public class LoggerResourceBundle {
    public static void main(String[] args) {
        Logger log = Logger.getLogger("app", "messages");
        log.info("greeting");
    }
}
