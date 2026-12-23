/**
 * A field that two stores give two classes. A test tells the optimizer that it only holds a
 * {@code Square}.
 */
public class ExactFieldTrap {
    static abstract class Shape {
        abstract String name();
    }

    static final class Square extends Shape {
        String name() {
            return "square";
        }
    }

    static final class Circle extends Shape {
        String name() {
            return "circle";
        }
    }

    static final class Box {
        Shape shape = new Square();

        void round() {
            shape = new Circle();
        }
    }

    /** The box is read from a static field, so it keeps its object and its field. */
    static Box box;

    public static void main(String[] args) {
        box = new Box();
        box.round();
        switch (args[0]) {
            case "call" -> System.out.println(box.shape.name());
            case "test" -> System.out.println(box.shape instanceof Circle);
            default -> {
                Square square = (Square) box.shape;
                System.out.println(square == null);
            }
        }
    }
}
