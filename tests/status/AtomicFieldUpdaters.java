import java.util.concurrent.atomic.AtomicIntegerFieldUpdater;

/** Missing: the three atomic field updater classes. */
public class AtomicFieldUpdaters {
    volatile int count;

    public static void main(String[] args) {
        AtomicIntegerFieldUpdater<AtomicFieldUpdaters> updater =
                AtomicIntegerFieldUpdater.newUpdater(AtomicFieldUpdaters.class, "count");
        System.out.println(updater.get(new AtomicFieldUpdaters()));
    }
}
