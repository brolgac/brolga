import java.nio.channels.*;

public class SelectorIdle {
    public static void main(String[] args) throws Exception {
        try (var s = Selector.open()) {
            System.out.println(s.select(1) + " " + s.select(x -> {}, 1));
            try { s.select(-1); } catch (IllegalArgumentException e) { System.out.println("negative"); }
            try { s.select(null, -1); } catch (NullPointerException e) { System.out.println("null"); }
            s.wakeup().wakeup();
            System.out.println(s.select(0));
            Thread.currentThread().interrupt();
            System.out.println(s.select() + " " + Thread.interrupted());
            Thread t = Thread.startVirtualThread(() -> s.wakeup());
            System.out.println(s.select(x -> {}));
            t.join();
            if (System.getenv("STALL") != null) s.select();
        }
    }
}
