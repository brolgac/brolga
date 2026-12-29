package app;
import org.jspecify.annotations.*;
@NullMarked
public class Main {
    public static void main(String[] args) {
        base.Shown shown = new base.Shown();
        shown.get().length();
        shown.put(null);
    }
}
