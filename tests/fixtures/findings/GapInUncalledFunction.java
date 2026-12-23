// The only unsupported call is in `report`, and the only call of `report` is in a handler that
// cannot run.
public class GapInUncalledFunction {
    static class Point {
        final int y;

        Point(int y) {
            this.y = y;
        }
    }

    static void report() {
        System.out.println(GapInUncalledFunction.class.getDeclaredMethods().length);
    }

    // The cast is proven, so the optimizer removes its handler.
    static int guarded(int y) {
        Object point = new Point(y);
        try {
            return ((Point) point).y;
        } catch (ClassCastException e) {
            report();
            return 0;
        }
    }

    public static void main(String[] args) {
        System.out.println(guarded(args.length + 4));
    }
}
