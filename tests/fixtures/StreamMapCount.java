import java.util.stream.Stream;

/** count() on a sized stream does not run the mapper, as on the JVM. */
public class StreamMapCount {
    public static void main(String[] args) {
        try {
            long count = Stream.of("a", "b").map(s -> {
                throw new IllegalStateException("mapper ran");
            }).count();
            System.out.println("count " + count);
        } catch (IllegalStateException e) {
            System.out.println("threw " + e.getMessage());
        }
    }
}
