import java.util.ArrayList;
import java.util.List;

// Allocates a few objects and ends with status 0, unless the runtime reads a bad variable. Also
// prints the environment variables that its arguments name.
public class Privileged {
    public static void main(String[] args) {
        List<String> words = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            words.add("word" + i);
        }
        System.out.println(words.size());
        for (String name : args) {
            System.out.println(name + "=" + System.getenv(name));
        }
    }
}
