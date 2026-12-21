// An intermediate stream operation built from a gatherer.
import java.util.stream.Gatherers;
import java.util.stream.Stream;

public class StreamGatherers {
    public static void main(String[] args) {
        System.out.println(Stream.of(1, 2, 3).gather(Gatherers.windowFixed(2)).toList());
    }
}
