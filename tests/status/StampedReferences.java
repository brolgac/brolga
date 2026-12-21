import java.util.concurrent.atomic.AtomicStampedReference;

public class StampedReferences {
    public static void main(String[] args) {
        System.out.println(new AtomicStampedReference<String>("a", 1).getStamp());
    }
}
