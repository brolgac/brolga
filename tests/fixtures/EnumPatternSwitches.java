/**
 * Pattern {@code switch} over enum selectors ({@code SwitchBootstraps.enumSwitch}) and qualified
 * enum constants in pattern {@code switch} over other selectors ({@code typeSwitch} with
 * {@code EnumDesc} labels).
 */
public class EnumPatternSwitches {
    enum Color { RED, GREEN, BLUE, ALPHA }

    sealed interface Shape permits Square, Direction, Circle {
    }

    record Square(int side) implements Shape {
    }

    record Circle(int radius) implements Shape {
    }

    enum Direction implements Shape { NORTH, SOUTH, EAST, WEST }

    enum Planet {
        MERCURY {
            @Override
            String note() {
                return "closest";
            }
        },
        EARTH;

        String note() {
            return "plain";
        }
    }

    static String colors(Color c) {
        return switch (c) {
            case null -> "null";
            case RED -> "red";
            case Color x when x.ordinal() == 1 -> "guarded " + x;
            case Color.BLUE -> "qualified blue";
            case Color other -> "other " + other.name();
        };
    }

    static String colorsWithDefault(Color c) {
        return switch (c) {
            case GREEN, BLUE -> "green or blue";
            case Color x when x.name().startsWith("A") -> "starts with A";
            default -> "default " + c;
        };
    }

    static String shapes(Shape s) {
        return switch (s) {
            case Direction.NORTH -> "north";
            case Direction.SOUTH, Direction.EAST -> "south or east";
            case Direction d when d.ordinal() > 2 -> "late direction " + d;
            case Direction d -> "direction " + d;
            case Square sq when sq.side() > 10 -> "big square";
            case Square sq -> "square " + sq.side();
            case Circle c -> "circle " + c.radius();
        };
    }

    static String objects(Object o) {
        return switch (o) {
            case null -> "null object";
            case Color.RED -> "the red constant";
            case Direction.WEST -> "the west constant";
            case Color c -> "some color " + c;
            case String str -> "string " + str;
            default -> "something else";
        };
    }

    static String planets(Planet p) {
        return switch (p) {
            case MERCURY -> "first, " + p.note();
            case Planet x -> x + ", " + x.note();
        };
    }

    static int statementSwitch(Color c) {
        int score = 0;
        switch (c) {
            case RED:
                score += 1;
            case GREEN:
                score += 10;
                break;
            case Color x when x == Color.BLUE:
                score += 100;
                break;
            default:
                score = -1;
        }
        return score;
    }

    public static void main(String[] args) {
        System.out.println(colors(null));
        for (Color c : Color.values()) {
            System.out.println(colors(c) + " | " + colorsWithDefault(c) + " | " + statementSwitch(c));
        }
        for (Direction d : Direction.values()) {
            System.out.println(shapes(d));
        }
        System.out.println(shapes(new Square(3)) + " | " + shapes(new Square(30)) + " | " + shapes(new Circle(2)));
        Object[] things = {null, Color.RED, Color.GREEN, Direction.WEST, Direction.NORTH, "text", 5};
        for (Object o : things) {
            System.out.println(objects(o));
        }
        for (Planet p : Planet.values()) {
            System.out.println(planets(p));
        }
        try {
            colorsWithDefault(null);
        } catch (NullPointerException e) {
            System.out.println("null selector without case null: NullPointerException");
        }
        try {
            shapes(null);
        } catch (NullPointerException e) {
            System.out.println("null shape: NullPointerException");
        }
    }
}
