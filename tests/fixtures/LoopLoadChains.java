public class LoopLoadChains {
    interface Sized { int size(); }
    static class Parent {
        final int[] values;
        Parent(int size) { values = new int[size]; }
    }
    static final class Child extends Parent implements Sized {
        int marker;
        Child(int size) { super(size); marker = size + 1; }
        public int size() { return values.length; }
    }
    static final class Known {
        final Child child = new Child(7);
        final Sized sized = new Child(9);
    }
    static final class Maybe {
        final Child child;
        Maybe(Child child) { this.child = child; }
    }

    static Child saved;

    static int parentLength(Parent parent) { return parent.values.length; }

    static int widened(Child child, int rounds) {
        int sum = child.marker;
        for (int i = 0; i < rounds; i++) {
            sum += parentLength(child);
        }
        return sum;
    }

    static int known(Known holder, int rounds) {
        int sum = 0;
        for (int i = 0; i < rounds; i++) {
            Parent parent = holder.child;
            sum += parent.values.length;
        }
        return sum;
    }

    static int throughInterface(Known holder, int rounds) {
        int sum = 0;
        for (int i = 0; i < rounds; i++) {
            sum += holder.sized.size();
        }
        return sum;
    }

    static int nullable(Maybe holder, int rounds) {
        int sum = 0;
        for (int i = 0; i < rounds; i++) {
            Parent parent = holder.child;
            sum += parent.values.length;
        }
        return sum;
    }

    static int guarded(Maybe holder, int rounds) {
        int sum = 0;
        try {
            for (int i = 0; i < rounds; i++) {
                Parent parent = holder.child;
                sum += parent.values.length;
            }
        } catch (NullPointerException expected) {
            System.out.println("caught after " + sum);
        } finally {
            System.out.println("finally " + rounds);
        }
        return sum;
    }

    public static void main(String[] args) {
        saved = new Child(13);
        System.out.println(widened(saved, 0));
        System.out.println(widened(saved, 4));
        Known known = new Known();
        System.out.println(known(known, 0));
        System.out.println(known(known, 6));
        System.out.println(throughInterface(known, 0));
        System.out.println(throughInterface(known, 6));
        Maybe empty = new Maybe(null);
        Maybe full = new Maybe(new Child(11));
        System.out.println(nullable(empty, 0));
        System.out.println(nullable(full, 0));
        System.out.println(nullable(full, 6));
        try {
            System.out.println(nullable(empty, 1));
        } catch (NullPointerException expected) {
            System.out.println("null child");
        }
        System.out.println(guarded(empty, 0));
        System.out.println(guarded(empty, 1));
        System.out.println(guarded(full, 6));
        System.out.println(guarded(null, 0));
        System.out.println(guarded(null, 1));
    }
}
