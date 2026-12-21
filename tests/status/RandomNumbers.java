import java.util.random.RandomGenerator;

// Choosing a generator by name: the JVM has an implementation for every name it lists.
public class RandomNumbers {
    public static void main(String[] args) {
        System.out.println(RandomGenerator.of("L64X128MixRandom").nextInt(10) < 10);
    }
}
