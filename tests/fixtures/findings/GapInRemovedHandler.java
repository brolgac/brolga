// The only unsupported call is in a handler that cannot run.
public class GapInRemovedHandler {
    static class Point {
        final int y;

        Point(int y) {
            this.y = y;
        }
    }

    public static void main(String[] args) {
        Object point = new Point(args.length + 4);
        int y;
        // The cast is proven, so the optimizer removes its handler.
        try {
            y = ((Point) point).y;
        } catch (ClassCastException e) {
            y = GapInRemovedHandler.class.getDeclaredMethods().length;
        }
        System.out.println(y);
    }
}
