import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Stack;
import java.util.TreeSet;
import java.util.Vector;

/**
 * Many streams over very small collections, where the cost of making the stream outweighs the
 * traversal. Arguments are the source, the repetition count and optionally the number of elements,
 * 3 unless given. Prints a checksum only, so builds can be compared with hyperfine.
 */
public class StreamSmallBench {
    static final class Own extends ArrayList<Integer> {
    }

    public static void main(String[] args) {
        List<Integer> items = new ArrayList<>();
        for (int i = 1; i <= (args.length > 2 ? Integer.parseInt(args[2]) : 3); i++) {
            items.add(i);
        }
        Collection<Integer> source = switch (args[0]) {
            case "ArrayList" -> new ArrayList<>(items);
            case "HashSet" -> new HashSet<>(items);
            case "LinkedList" -> new LinkedList<>(items);
            case "TreeSet" -> new TreeSet<>(items);
            case "ArrayDeque" -> new ArrayDeque<>(items);
            case "PriorityQueue" -> new PriorityQueue<>(items);
            case "Vector" -> new Vector<>(items);
            case "Stack" -> {
                Stack<Integer> stack = new Stack<>();
                stack.addAll(items);
                yield stack;
            }
            case "List.of" -> List.copyOf(items);
            case "subList" -> new ArrayList<>(items).subList(0, items.size());
            case "subclass" -> {
                Own own = new Own();
                own.addAll(items);
                yield own;
            }
            default -> throw new IllegalArgumentException(args[0]);
        };
        int reps = Integer.parseInt(args[1]);
        long check = 0;
        for (int r = 0; r < reps; r++) {
            int skip = r & 3;
            check += source.stream().filter(x -> x > skip).count();
        }
        System.out.println(check);
    }
}
