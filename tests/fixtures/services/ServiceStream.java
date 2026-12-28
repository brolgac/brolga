import java.util.ServiceLoader;
import java.util.Spliterator;

/** What the stream of a ServiceLoader reports: characteristics, and whether the size is known. */
public class ServiceStream {
    public static void main(String[] args) {
        var stream = ServiceLoader.load(Runnable.class).stream().spliterator();
        System.out.println(stream.characteristics() + " " + stream.estimateSize() + " " + stream.getExactSizeIfKnown());
        System.out.println(stream.characteristics() == Spliterator.ORDERED);
    }
}
