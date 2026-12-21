/**
 * Locals with more than one store, which stay local slots after promotion, read where control
 * joins: after an if/else, in an exception handler, and after or inside a loop. Each method that
 * returns the slot's value shows whether the compiler may prove it non-null; each that
 * dereferences it shows that a null in the slot still throws.
 */
public class NonnullSlots {
    static void mayThrow(boolean thrown) {
        if (thrown) {
            throw new IllegalStateException("thrown");
        }
    }

    static String bothStoreNonnull(boolean left) {
        String s;
        if (left) {
            s = "left";
        } else {
            s = String.valueOf(7);
        }
        return s;
    }

    static String oneStoresNull(boolean left) {
        String s;
        if (left) {
            s = "left";
        } else {
            s = null;
        }
        return s;
    }

    static int oneStoresNullThenLength(boolean left) {
        String s;
        if (left) {
            s = "left";
        } else {
            s = null;
        }
        return s.length();
    }

    // The slot is non-null where the try body starts, then the body stores null before the
    // throwing call, so the handler sees null.
    static String handlerSeesNull(boolean thrown) {
        String s;
        if (thrown) {
            s = "before";
        } else {
            s = "other";
        }
        try {
            s = null;
            mayThrow(thrown);
            s = "after";
        } catch (IllegalStateException e) {
            return s;
        }
        return s;
    }

    static int handlerDereferencesNull(boolean thrown) {
        String s;
        if (thrown) {
            s = "before";
        } else {
            s = "other";
        }
        try {
            s = null;
            mayThrow(thrown);
            s = "after";
        } catch (IllegalStateException e) {
            return s.length();
        }
        return s.length();
    }

    // Every store the handler can see is non-null.
    static String handlerSeesNonnull(boolean thrown) {
        String s = null;
        try {
            s = "inside";
            mayThrow(thrown);
            s = "done";
        } catch (IllegalStateException e) {
            return s;
        }
        return s;
    }

    // Reassigned in a loop: never null here, but the back edge keeps the compiler from saying so.
    static String afterLoop(int n) {
        String s = "start";
        for (int i = 0; i < n; i++) {
            s = "next" + i;
        }
        return s;
    }

    static int loopDereferences(int n) {
        String s = "start";
        int total = 0;
        for (int i = 0; i < n; i++) {
            total += s.length();
            if (i == 1) {
                s = null;
            } else {
                s = "next";
            }
        }
        return total;
    }

    static String show(String s) {
        return s == null ? "null" : s;
    }

    static void length(String label, java.util.function.IntSupplier call) {
        try {
            System.out.println(label + " " + call.getAsInt());
        } catch (NullPointerException e) {
            System.out.println(label + " NullPointerException");
        }
    }

    public static void main(String[] args) {
        boolean many = args.length > 5;
        System.out.println("both " + show(bothStoreNonnull(many)) + " " + show(bothStoreNonnull(!many)));
        System.out.println("one " + show(oneStoresNull(many)) + " " + show(oneStoresNull(!many)));
        length("one length", () -> oneStoresNullThenLength(many));
        System.out.println("handler null " + show(handlerSeesNull(!many)) + " " + show(handlerSeesNull(many)));
        length("handler length thrown", () -> handlerDereferencesNull(!many));
        length("handler length", () -> handlerDereferencesNull(many));
        System.out.println("handler nonnull " + show(handlerSeesNonnull(!many)) + " " + show(handlerSeesNonnull(many)));
        System.out.println("after loop " + show(afterLoop(3)) + " " + show(afterLoop(0)));
        length("loop 1", () -> loopDereferences(1));
        length("loop 3", () -> loopDereferences(3));
    }
}
