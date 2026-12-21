// `Cell.read` and `Cell.add` are inlined behind a null check. Each wrapper reaches a null receiver
// a different way. A check that moved, or a field load that moved above it, would change what is
// printed here.
public class InlinedNullReceivers {
    static int effects;

    static final class Cell {
        int x = 13;

        int read() {
            return x;
        }

        int add(int n) {
            effects += n;
            return x += n;
        }
    }

    // Only some iterations reach the receiver.
    static int branchInLoop(Cell c, int n) {
        int s = 0;
        for (int i = 0; i < n; i++) {
            if (i % 2 == 1) {
                s += c.read();
            }
        }
        return s;
    }

    // The receiver is a cell, its field is loaded twice, and on the next iteration it is `next`.
    static int nextIteration(Cell c, Cell next) {
        int s = 0;
        for (int i = 0; i < 3; i++) {
            effects += c.read();
            s += c.read();
            c = next;
        }
        return s;
    }

    static int afterLoad(Cell loaded, Cell c) {
        int s = loaded.x;
        effects += s;
        return s + c.read();
    }

    static int argument(int n) {
        effects++;
        return 20 / n;
    }

    static int afterCall(Cell c, int n) {
        int j = argument(n);
        return c.read() + j;
    }

    static int callAsArgument(Cell c, int n) {
        return c.add(argument(n));
    }

    public static void main(String[] args) {
        Cell cell = new Cell();
        for (int i = args.length; i < 15; i++) {
            try {
                // A call inside `try` is not inlined, so each wrapper stays a function.
                System.out.println(
                        switch (i) {
                            case 0 -> branchInLoop(null, 0);
                            case 1 -> branchInLoop(null, 1);
                            case 2 -> branchInLoop(null, 4);
                            case 3 -> branchInLoop(cell, 4);
                            case 4 -> nextIteration(cell, null);
                            case 5 -> nextIteration(cell, cell);
                            case 6 -> afterLoad(cell, null);
                            case 7 -> afterLoad(cell, cell);
                            case 8 -> afterCall(null, 0);
                            case 9 -> afterCall(null, 1);
                            case 10 -> afterCall(cell, 1);
                            case 11 -> callAsArgument(null, 0);
                            case 12 -> callAsArgument(null, 2);
                            case 13 -> callAsArgument(cell, 2);
                            default -> nextIteration(null, cell);
                        });
            } catch (ArithmeticException | NullPointerException e) {
                System.out.println(e.getClass().getName());
                for (StackTraceElement frame : e.getStackTrace()) {
                    System.out.println(frame);
                }
            }
            System.out.println(effects);
        }
    }
}
