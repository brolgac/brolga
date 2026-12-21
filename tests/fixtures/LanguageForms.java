import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

// Language forms that javac lowers to plain bytecode: text blocks, `var`, labeled jumps,
// enhanced `for`, user generic classes and bridge methods, varargs, inner, local and anonymous
// classes, instance initializers, enums with bodies, classic `switch` on enums and strings,
// record patterns in `instanceof`, and interface static and private methods.
public class LanguageForms {
    interface Shape {
        double area();

        static Shape unit() {
            return () -> 1.0;
        }

        default String describe() {
            return label() + " " + area();
        }

        private String label() {
            return "shape";
        }
    }

    enum Planet {
        MERCURY(3.303e+23, 2.4397e6),
        EARTH(5.976e+24, 6.37814e6) {
            @Override
            String nickname() {
                return "home";
            }
        };

        private final double mass;
        private final double radius;

        Planet(double mass, double radius) {
            this.mass = mass;
            this.radius = radius;
        }

        double surfaceGravity() {
            return 6.67300E-11 * mass / (radius * radius);
        }

        String nickname() {
            return name().toLowerCase();
        }
    }

    record Point(int x, int y) {}

    record Line(Point from, Point to) {}

    static final class Box<T extends Comparable<T>> implements Comparable<Box<T>> {
        private final T value;

        Box(T value) {
            this.value = value;
        }

        T get() {
            return value;
        }

        @Override
        public int compareTo(Box<T> other) {
            return value.compareTo(other.value);
        }
    }

    static final class Countdown implements Iterable<Integer> {
        private final int from;

        Countdown(int from) {
            this.from = from;
        }

        @Override
        public Iterator<Integer> iterator() {
            return new Iterator<>() {
                private int next = from;

                @Override
                public boolean hasNext() {
                    return next > 0;
                }

                @Override
                public Integer next() {
                    return next--;
                }
            };
        }
    }

    private final List<String> log = new ArrayList<>();
    private int counter;

    {
        log.add("instance initializer");
        counter = 10;
    }

    final class Inner {
        int bump(int by) {
            counter += by;
            return counter;
        }
    }

    static <T extends Comparable<T>> T largest(List<T> items) {
        T best = items.get(0);
        for (T item : items) {
            if (item.compareTo(best) > 0) {
                best = item;
            }
        }
        return best;
    }

    static int sum(String label, int... values) {
        int total = 0;
        for (int v : values) {
            total += v;
        }
        System.out.println(label + " " + values.length + " " + total);
        return total;
    }

    static String planetSwitch(Planet p) {
        switch (p) {
            case MERCURY:
                return "closest";
            case EARTH:
                return "third";
            default:
                return "other";
        }
    }

    static int planetArrow(Planet p) {
        return switch (p) {
            case MERCURY -> 1;
            case EARTH -> 3;
        };
    }

    static int stringSwitch(String s) {
        switch (s) {
            case "alpha":
                return 1;
            case "beta":
            case "gamma":
                return 2;
            case "Aa":
                return 3;
            case "BB":
                return 4;
            default:
                return 0;
        }
    }

    static String lineLength(Object o) {
        if (o instanceof Line(Point(var x1, var y1), Point(int x2, int y2))) {
            return "dx=" + (x2 - x1) + " dy=" + (y2 - y1);
        }
        return "not a line";
    }

    static String labeledLoops() {
        StringBuilder out = new StringBuilder();
        outer:
        for (int i = 0; i < 5; i++) {
            inner:
            for (int j = 0; j < 5; j++) {
                if (j == i) {
                    continue outer;
                }
                if (i == 4) {
                    break outer;
                }
                if (j > 2) {
                    break inner;
                }
                out.append(i).append(j).append(' ');
            }
        }
        return out.toString().trim();
    }

    public static void main(String[] args) {
        String block = """
                Text blocks keep "quotes",
                  relative indentation,\tescapes \
                and joined lines.
                """;
        System.out.print(block);

        var names = new ArrayList<String>();
        names.add("pear");
        names.add("apple");
        names.add("quince");
        for (var name : names) {
            System.out.println(name.length());
        }
        var total = 0L;
        for (var i = 0; i < 4; i++) {
            total += (long) i << 33;
        }
        System.out.println(total);

        System.out.println(labeledLoops());

        int[] squares = {1, 4, 9, 16};
        int acc = 0;
        for (int sq : squares) {
            acc += sq;
        }
        System.out.println(acc);
        for (int n : new Countdown(3)) {
            System.out.print(n + " ");
        }
        System.out.println();

        System.out.println(largest(names));
        System.out.println(largest(List.of(3, 11, 7)));
        List<Box<String>> boxes = new ArrayList<>();
        boxes.add(new Box<>("m"));
        boxes.add(new Box<>("c"));
        boxes.add(new Box<>("x"));
        System.out.println(largest(boxes).get());
        Comparable<Box<String>> raw = boxes.get(0);
        System.out.println(raw.compareTo(boxes.get(1)) > 0);

        sum("none");
        sum("three", 1, 2, 3);
        sum("array", new int[] {5, 6});

        LanguageForms forms = new LanguageForms();
        System.out.println(forms.log);
        LanguageForms.Inner inner = forms.new Inner();
        System.out.println(inner.bump(5) + " " + inner.bump(-2) + " " + forms.counter);

        int base = 100;
        class Adder {
            int add(int x) {
                return base + x;
            }
        }
        System.out.println(new Adder().add(23));
        Shape square = new Shape() {
            @Override
            public double area() {
                return base / 25.0;
            }
        };
        System.out.println(square.describe());
        System.out.println(Shape.unit().describe());

        for (Planet p : Planet.values()) {
            System.out.printf("%s %d %s %.2f %s %d%n", p, p.ordinal(), planetSwitch(p), p.surfaceGravity(),
                    p.nickname(), planetArrow(p));
        }
        System.out.println(Planet.valueOf("EARTH").compareTo(Planet.MERCURY));
        System.out.println(Planet.EARTH.getClass() == Planet.class);
        System.out.println(Planet.EARTH.getDeclaringClass() == Planet.class);

        for (String s : new String[] {"alpha", "beta", "gamma", "Aa", "BB", "delta"}) {
            System.out.print(stringSwitch(s) + " ");
        }
        System.out.println();

        System.out.println(lineLength(new Line(new Point(1, 2), new Point(4, 8))));
        System.out.println(lineLength(new Point(1, 2)));

        int[] counts = new int[3];
        int k = 0;
        counts[k++] += 2;
        counts[k++] -= 3;
        counts[k] <<= 4;
        counts[k] |= 5;
        char c = 'a';
        c += 2;
        c++;
        System.out.println(counts[0] + " " + counts[1] + " " + counts[2] + " " + c + " " + (int) c);
    }
}
