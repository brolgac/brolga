import java.util.EnumMap;
import java.util.EnumSet;

/**
 * Each enum here is reached only through a library path that reads its constants by class:
 * Class.getEnumConstants, Enum.valueOf(Class, String), EnumSet and EnumMap. No code names a
 * constant or calls values() directly.
 */
public class EnumConstantsUntouched {
    enum Direct {
        NORTH, SOUTH;

        static {
            System.out.println("Direct initialized");
        }
    }

    enum ByName {
        RED, GREEN, BLUE;

        static {
            System.out.println("ByName initialized");
        }
    }

    enum InSet {
        A, B, C
    }

    enum AsKey {
        X, Y
    }

    enum WithBodies {
        PLUS {
            @Override
            int apply(int a, int b) {
                return a + b;
            }
        },
        TIMES {
            @Override
            int apply(int a, int b) {
                return a * b;
            }
        };

        abstract int apply(int a, int b);
    }

    enum Empty {
    }

    public static void main(String[] args) {
        System.out.println("start");
        Direct[] direct = Direct.class.getEnumConstants();
        System.out.println(direct.length + " " + direct[0] + " " + direct[1]);

        System.out.println(Enum.valueOf(ByName.class, "GREEN").ordinal());
        try {
            Enum.valueOf(ByName.class, "PURPLE");
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage());
        }

        EnumSet<InSet> set = EnumSet.allOf(InSet.class);
        System.out.println(set + " " + set.size());
        System.out.println(EnumSet.complementOf(EnumSet.noneOf(InSet.class)));

        EnumMap<AsKey, String> map = new EnumMap<>(AsKey.class);
        System.out.println(map + " " + map.size());

        int folded = 1;
        for (WithBodies op : EnumSet.allOf(WithBodies.class)) {
            folded = op.apply(folded, 3);
            System.out.println(op + " " + folded);
        }

        System.out.println(EnumSet.noneOf(Empty.class) + " " + Empty.class.getEnumConstants().length);
        System.out.println(String.class.getEnumConstants());
    }
}
