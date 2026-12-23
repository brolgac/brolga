import java.util.function.Supplier;

public class UnderDescribed extends Described {
    @Override
    public String toString() {
        return super.toString() + " after";
    }

    public String referred() {
        Supplier<String> text = super::toString;
        return text.get();
    }
}
