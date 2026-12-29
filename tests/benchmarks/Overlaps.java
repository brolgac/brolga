import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Asks a list of boxes whether a point is free, as a game does for each step of a path. */
public class Overlaps {
    record Box(float west, float north, float bottom, float east, float south, float top) {
        boolean overlaps(float x, float y, float radius) {
            return x + radius > west && x - radius < east && y + radius > north && y - radius < south;
        }
    }

    private final List<Box> boxes = new ArrayList<>();

    boolean free(float x, float y) {
        for (int i = 0; i < boxes.size(); i++) {
            if (boxes.get(i).overlaps(x, y, .31f)) {
                return false;
            }
        }
        return true;
    }

    public static void main(String[] args) {
        int count = Integer.parseInt(args[0]);
        int rounds = Integer.parseInt(args[1]);
        var random = new Random(1);
        var world = new Overlaps();
        for (int i = 0; i < count; i++) {
            float x = random.nextFloat() * 1000;
            float y = random.nextFloat() * 1000;
            world.boxes.add(new Box(x, y, 0, x + 2, y + 2, 3));
        }
        for (int repeat = 0; repeat < 3; repeat++) {
            long start = System.nanoTime();
            int free = 0;
            float x = 0;
            float y = 0;
            for (int i = 0; i < rounds; i++) {
                x = (x + 7.3f) % 1000;
                y = (y + 3.1f) % 1000;
                if (world.free(x, y)) {
                    free++;
                }
            }
            long spent = System.nanoTime() - start;
            System.out.println(free + " free, " + spent * 100 / rounds / count / 100.0 + " ns a box");
        }
    }
}
