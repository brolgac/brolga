// Interface calls whose receiver the compiler cannot prove to implement the interface. The first
// argument picks one kind of call.
public class BenchInterfaceCall {
    // one implementer, so the call is direct
    interface Single {
        int apply(int x);
    }

    static final class Add implements Single {
        final int step;

        Add(int step) {
            this.step = step;
        }

        public int apply(int x) {
            return x + step;
        }
    }

    // three implementers, so the call goes through the itable
    interface Shape {
        int area(int side);
    }

    static final class Square implements Shape {
        public int area(int side) {
            return side * side;
        }
    }

    static final class Strip implements Shape {
        public int area(int side) {
            return side;
        }
    }

    static final class Dot implements Shape {
        public int area(int side) {
            return 1;
        }
    }

    // a default method that many classes inherit, so the direct call accepts many classes
    interface Tagged {
        default int tag(int x) {
            return x ^ 5;
        }
    }

    static class T0 implements Tagged {}

    static class T1 implements Tagged {}

    static class T2 implements Tagged {}

    static class T3 implements Tagged {}

    static class T4 implements Tagged {}

    static class T5 implements Tagged {}

    static class T6 implements Tagged {}

    static class T7 implements Tagged {}

    // a default method whose implementers have other classes between them in subtype id order,
    // more ranges than a receiver check tests inline
    interface Spread {
        default int tag(int x) {
            return x ^ 3;
        }
    }

    static class U0 implements Spread {}

    static class U1 {}

    static class U2 implements Spread {}

    static class U3 {}

    static class U4 implements Spread {}

    static class U5 {}

    static class U6 implements Spread {}

    static class U7 {}

    static class U8 implements Spread {}

    static class U9 {}

    static Object between;

    static final class Holder {
        Single op;
    }

    static long parameter(Single op, int n) {
        long total = 0;
        for (int i = 0; i < n; i++) {
            total += op.apply(i);
        }
        return total;
    }

    static long field(Holder holder, int n) {
        long total = 0;
        for (int i = 0; i < n; i++) {
            total += holder.op.apply(i);
        }
        return total;
    }

    static long elements(Single[] ops, int n) {
        long total = 0;
        for (int i = 0; i < n; i++) {
            total += ops[i & 7].apply(i);
        }
        return total;
    }

    static long table(Shape[] shapes, int n) {
        long total = 0;
        for (int i = 0; i < n; i++) {
            total += shapes[i & 7].area(i & 1023);
        }
        return total;
    }

    static long inherited(Tagged[] tagged, int n) {
        long total = 0;
        for (int i = 0; i < n; i++) {
            total += tagged[i & 7].tag(i);
        }
        return total;
    }

    static long spread(Spread[] spread, int n) {
        long total = 0;
        for (int i = 0; i < n; i++) {
            total += spread[i & 7].tag(i);
        }
        return total;
    }

    public static void main(String[] args) {
        int n = 200_000_000;
        Single[] ops = new Single[8];
        for (int i = 0; i < ops.length; i++) {
            ops[i] = new Add(i + 1);
        }
        Holder holder = new Holder();
        holder.op = ops[2];
        Shape[] shapes = {
            new Square(), new Strip(), new Dot(), new Square(),
            new Strip(), new Dot(), new Square(), new Strip()
        };
        Tagged[] tagged = {
            new T0(), new T1(), new T2(), new T3(), new T4(), new T5(), new T6(), new T7()
        };
        Spread[] spread = {
            new U0(), new U2(), new U4(), new U6(), new U8(), new U0(), new U2(), new U4()
        };
        between = new Object[] {new U1(), new U3(), new U5(), new U7(), new U9()};
        long result = switch (args[0]) {
            case "parameter" -> parameter(ops[args.length], n);
            case "field" -> field(holder, n);
            case "elements" -> elements(ops, n);
            case "table" -> table(shapes, n);
            case "inherited" -> inherited(tagged, n);
            case "spread" -> spread(spread, n);
            default -> throw new IllegalArgumentException(args[0]);
        };
        System.out.println(args[0] + " " + result);
    }
}
