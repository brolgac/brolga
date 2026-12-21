import java.util.Date;
import java.util.logging.Level;
import java.util.logging.Logger;

public class LoggingMessageDate {
    public static void main(String[] args) {
        Logger.getLogger("probe").log(Level.INFO, "on {0,date,yyyy-MM-dd}", new Date(0));
    }
}
