// A sort by a comparator whose only part from the program is a method reference to library
// code. The copy of the sort calls nothing, so it polls where it enters the reference.
import java.util.*;

public class ShapePolls {
    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread());
        String[] words = {"pear", "fig", "banana", "kiwi", "apple", "date"};
        Comparator<String> order = String::compareTo;
        Arrays.sort(words, order.reversed());
        System.out.println(Arrays.toString(words));
    }
}
