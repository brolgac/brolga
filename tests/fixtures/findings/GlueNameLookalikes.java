import java.util.function.Supplier;

// Text and names that resemble the library's internal package, none of which refers to it.
public class GlueNameLookalikes {
    static final String CLASS_NAME = "brolga/internal/WaitQueue";
    static final String DESCRIPTOR = "(Lbrolga/internal/WaitQueue;)V";

    static class Holder {
        final Supplier<String> name = () -> CLASS_NAME;
    }

    public static void main(String[] args) {
        System.out.println(CLASS_NAME + " " + DESCRIPTOR);
        System.out.println(new Holder().name.get().length());
        System.out.println(java.time.Duration.ofSeconds(90));
        java.util.concurrent.locks.ReentrantLock lock = new java.util.concurrent.locks.ReentrantLock();
        lock.lock();
        lock.unlock();
        System.out.println(java.util.logging.Logger.getLogger("app").getName());
    }
}
