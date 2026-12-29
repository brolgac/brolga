package base;
import org.jspecify.annotations.*;
@NullMarked
class Parent {
    public @Nullable String get() { return null; }
    public void put(String value) {}
}
public class Shown extends Parent {}
