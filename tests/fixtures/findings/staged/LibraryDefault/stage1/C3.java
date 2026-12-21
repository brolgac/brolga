import java.util.random.RandomGenerator;

// A library interface may carry a default the JDK has and this library does not. The library
// supertype RandomGenerator declares methods, so C3 may rely on one for futureDefault.
public class C3 implements I3, RandomGenerator {
    public long nextLong() {
        return 0;
    }

    public static void main(String[] args) {
        System.out.println(new C3().futureDefault(0, 1) != null);
    }
}
