import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/**
 * Draws from every unseeded generator and prints, for each, whether the previous run drew the same.
 * The file the argument names holds that run's clock reading and draws.
 */
public class UnseededRandom {
    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            System.out.println(BigInteger.valueOf(2147483647L).isProbablePrime(10));
            return;
        }
        List<Integer> shuffled = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            shuffled.add(i);
        }
        Collections.shuffle(shuffled);
        List<String> drawn = List.of(
                "clock " + System.currentTimeMillis(),
                "shuffle " + shuffled,
                "Math " + Math.random(),
                "StrictMath " + StrictMath.random(),
                "Random " + new Random().nextLong(),
                "factory " + RandomGenerator.of("Random").nextLong(),
                "ThreadLocalRandom " + ThreadLocalRandom.current().nextLong());

        Path file = Path.of(args[0]);
        if (Files.exists(file)) {
            List<String> before = Files.readAllLines(file);
            for (int i = 1; i < drawn.size(); i++) {
                String name = drawn.get(i).substring(0, drawn.get(i).indexOf(' '));
                System.out.println(name + " repeats " + drawn.get(i).equals(before.get(i)));
            }
        }
        Files.write(file, drawn);
    }
}
