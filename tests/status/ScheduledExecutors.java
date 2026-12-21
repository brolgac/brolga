import java.util.concurrent.Executors;

public class ScheduledExecutors {
    public static void main(String[] args) {
        Executors.newScheduledThreadPool(1).shutdown();
    }
}
