import java.util.stream.Gatherers;
import java.util.stream.Stream;
public class Gather {
    public static void main(String[] args) { System.out.println(Stream.of(1, 2).gather(Gatherers.windowFixed(2)).toList()); }
}
