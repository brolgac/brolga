import java.util.function.IntSupplier;

public class Main {
    public static void main(String[] args) {
        IntSupplier size = new brolga.internal.WaitQueue()::size;
        System.out.println(size.getAsInt());
    }
}
