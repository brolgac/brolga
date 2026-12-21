import java.util.function.Supplier;

public class Ref8 {
    public static void main(String[] args) {
        Supplier<K8> make = K8::new;
        System.out.println(make.get() != null);
    }
}
