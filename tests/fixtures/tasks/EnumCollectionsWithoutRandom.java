import java.util.EnumMap;
import java.util.EnumSet;

/**
 * An {@code EnumSet} and an {@code EnumMap}, which reach {@code values()} of enums, in a program
 * that uses no random numbers: it links nothing of the generator names.
 */
public class EnumCollectionsWithoutRandom {
    private enum Color {
        RED, GREEN, BLUE
    }

    public static void main(String[] args) {
        EnumSet<Color> set = EnumSet.complementOf(EnumSet.of(Color.GREEN));
        EnumMap<Color, Integer> map = new EnumMap<>(Color.class);
        for (Color color : set) {
            map.put(color, color.ordinal());
        }
        System.out.println(set + " " + map);
    }
}
