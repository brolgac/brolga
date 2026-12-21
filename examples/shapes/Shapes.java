import java.util.List;

/** Records, sealed interfaces and pattern matching. */
public class Shapes {
    sealed interface Shape permits Circle, Rectangle, Group {}

    record Point(int x, int y) {}

    record Circle(Point centre, int radius) implements Shape {}

    record Rectangle(Point corner, int width, int height) implements Shape {}

    record Group(String name, List<Shape> members) implements Shape {}

    static double area(Shape shape) {
        return switch (shape) {
            case Circle(var centre, int r) -> Math.PI * r * r;
            case Rectangle(var corner, int w, int h) -> (double) w * h;
            case Group(var name, var members) -> members.stream().mapToDouble(Shapes::area).sum();
        };
    }

    static String describe(Shape shape) {
        return switch (shape) {
            case Circle(Point(int x, int y), int r) when x == 0 && y == 0 -> "circle of radius " + r + " at the origin";
            case Circle c -> "circle of radius " + c.radius() + " at " + c.centre();
            case Rectangle(var corner, int w, int h) when w == h -> "square of side " + w;
            case Rectangle r -> r.width() + " by " + r.height() + " rectangle";
            case Group(var name, var members) -> "group '" + name + "' of " + members.size();
        };
    }

    public static void main(String[] args) {
        Shape drawing = new Group("drawing", List.of(
                new Circle(new Point(0, 0), 2),
                new Circle(new Point(3, 4), 1),
                new Group("boxes", List.of(
                        new Rectangle(new Point(1, 1), 5, 5),
                        new Rectangle(new Point(9, 2), 2, 7)))));
        print(drawing, "");
        System.out.println(new Circle(new Point(1, 2), 3));
        System.out.println(new Point(1, 2).equals(new Point(1, 2)));
    }

    static void print(Shape shape, String indent) {
        System.out.printf("%s%s, area %.3f%n", indent, describe(shape), area(shape));
        if (shape instanceof Group(var name, var members)) {
            members.forEach(member -> print(member, indent + "  "));
        }
    }
}
