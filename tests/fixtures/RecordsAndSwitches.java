public class RecordsAndSwitches {
    record Point(int x, int y) {}
    record Item(String label, long id, boolean active, double weight) {}
    record Empty() {}

    sealed interface Expr permits Num, Add, Mul, Neg {}
    record Num(int value) implements Expr {}
    record Add(Expr left, Expr right) implements Expr {}
    record Mul(Expr left, Expr right) implements Expr {}
    record Neg(Expr inner) implements Expr {}

    static int eval(Expr e) {
        return switch (e) {
            case Num(int v) -> v;
            case Add(Expr l, Expr r) -> eval(l) + eval(r);
            case Mul(Expr l, Expr r) -> eval(l) * eval(r);
            case Neg(Expr inner) -> -eval(inner);
        };
    }

    static String describe(Expr e) {
        return switch (e) {
            case Num(int v) when v == 0 -> "zero";
            case Num(int v) when v < 0 -> "neg:" + v;
            case Num(int v) -> "pos:" + v;
            case Add(Num(int a), Num(int b)) when a == b -> "double:" + a;
            case Add(Expr l, Expr r) -> "add";
            case Mul(Expr l, Expr r) -> "mul";
            case Neg(Expr inner) -> "neg-expr";
        };
    }

    static String classify(Object obj) {
        return switch (obj) {
            case null -> "is-null";
            case String s when s.length() > 3 -> "long-str:" + s;
            case String s -> "short-str:" + s;
            case Integer i when i == 42 -> "answer";
            case Integer i -> "int:" + i;
            case Point(int x, int y) when x == y -> "diag:" + x;
            case Point(int x, int y) -> "pt:" + x + "," + y;
            default -> "other";
        };
    }

    static String classifyString(String s) {
        return switch (s) {
            case null -> "null-str";
            case "hello" -> "greeting";
            case "bye" -> "farewell";
            case String other when other.length() > 3 -> "long:" + other;
            case String other -> "short:" + other;
        };
    }

    static String classifyInteger(Integer n) {
        return switch (n) {
            case null -> "null-int";
            case 42 -> "the-answer";
            case Integer i when i < 0 -> "neg:" + i;
            case Integer i -> "num:" + i;
        };
    }

    public static void main(String[] args) {
        Point p1 = new Point(3, 4);
        Point p2 = new Point(3, 4);
        Point p3 = new Point(3, 5);
        System.out.println(p1);
        System.out.println(p1.equals(p2));
        System.out.println(p1.equals(p3));
        System.out.println(p1.equals(null));
        System.out.println(p1.equals("not-a-point"));
        System.out.println(p1.hashCode() == p2.hashCode());
        System.out.println(p1.hashCode());

        Item i1 = new Item("widget", 9001L, true, 2.5);
        Item i2 = new Item("widget", 9001L, true, 2.5);
        Item i3 = new Item(null, 0L, false, -0.0);
        Item i4 = new Item(null, 0L, false, 0.0);
        System.out.println(i1);
        System.out.println(i1.equals(i2));
        System.out.println(i1.hashCode());
        System.out.println(i3);
        System.out.println(i3.equals(i4));
        System.out.println(i3.hashCode());

        Empty e1 = new Empty();
        Empty e2 = new Empty();
        System.out.println(e1);
        System.out.println(e1.equals(e2));
        System.out.println(e1.hashCode());

        Expr ast = new Add(
            new Mul(new Num(6), new Num(7)),
            new Neg(new Add(new Num(2), new Num(3)))
        );
        System.out.println(eval(ast));
        System.out.println(describe(new Num(0)));
        System.out.println(describe(new Num(-9)));
        System.out.println(describe(new Num(5)));
        System.out.println(describe(new Add(new Num(4), new Num(4))));
        System.out.println(describe(new Add(new Num(4), new Num(5))));
        System.out.println(describe(ast));

        System.out.println(classify(null));
        System.out.println(classify("hi"));
        System.out.println(classify("worldwide"));
        System.out.println(classify(42));
        System.out.println(classify(7));
        System.out.println(classify(new Point(5, 5)));
        System.out.println(classify(new Point(1, 2)));
        System.out.println(classify(e1));

        System.out.println(classifyString(null));
        System.out.println(classifyString("hello"));
        System.out.println(classifyString("bye"));
        System.out.println(classifyString("worldwide"));
        System.out.println(classifyString("ok"));

        System.out.println(classifyInteger(null));
        System.out.println(classifyInteger(42));
        System.out.println(classifyInteger(-3));
        System.out.println(classifyInteger(9));
    }
}
