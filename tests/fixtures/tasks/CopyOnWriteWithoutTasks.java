import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * A copy-on-write list and set in a program that starts no thread: their changes hold a monitor,
 * which is a null check here, so the program links none of the scheduler.
 */
public class CopyOnWriteWithoutTasks {
    public static void main(String[] args) {
        CopyOnWriteArrayList<String> list = new CopyOnWriteArrayList<>(List.of("b", "a", "c"));
        list.addIfAbsent("d");
        list.removeIf(e -> e.equals("a"));
        list.sort(null);
        List<String> sub = list.subList(1, 3);
        sub.replaceAll(e -> {
            list.add("written over");
            return e + "!";
        });
        System.out.println(list + " " + sub + " " + list.reversed());

        CopyOnWriteArraySet<String> set = new CopyOnWriteArraySet<>(list);
        set.add("b");
        set.remove("b");
        System.out.println(set + " " + set.equals(new CopyOnWriteArraySet<>(set)));
    }
}
