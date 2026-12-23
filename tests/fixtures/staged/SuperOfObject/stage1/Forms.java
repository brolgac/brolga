import java.util.function.IntSupplier;
import java.util.function.Supplier;

public class Forms extends Lower {
    public String lambdas() {
        IntSupplier hash = () -> super.hashCode() == System.identityHashCode(this) ? 0 : super.hashCode();
        Supplier<String> text = super::toString;
        String shown = text.get();
        return hash.getAsInt() + " " + (shown.startsWith("Forms@") ? "Object's" : shown);
    }

    class Inner {
        String outer() {
            String shown = Forms.super.toString();
            return (shown.startsWith("Forms@") ? "Object's" : shown) + " " + Forms.super.equals("text");
        }
    }

    public String inner() {
        return new Inner().outer();
    }

    public String cloning() {
        try {
            return "cloned " + (super.clone() instanceof String);
        } catch (CloneNotSupportedException e) {
            return "not cloneable";
        }
    }
}
