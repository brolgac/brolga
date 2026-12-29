/** Reads in a loop that must stay there, or whose exception must come in its turn. */
public class LoopLoadLimits {
    static class Late {
        static final int[] DATA;

        static {
            System.out.println("Late starts");
            DATA = new int[5];
        }
    }

    static class Parent {
        int[] values = new int[2];
    }

    static final class Child extends Parent {
    }

    static final class Holder {
        Child child = new Child();
    }

    interface Sized {
        int size();
    }

    static final class Full implements Sized {
        final int[] data = new int[4];

        @Override
        public int size() {
            return data.length;
        }
    }

    static final class Empty implements Sized {
        @Override
        public int size() {
            return 1;
        }
    }

    static final class Box {
        final int[] values;

        Box(int... values) {
            this.values = values;
        }

        int at(int index) {
            return values[index];
        }
    }

    static final class Maybe {
        final Box box;

        Maybe(Box box) {
            this.box = box;
        }
    }

    static int initializes(int rounds) {
        int sum = 0;
        for (int i = 0; i < rounds; i++) {
            sum += Late.DATA.length;
        }
        return sum;
    }

    static int writtenThroughAnother(Parent parent, Child child, int rounds) {
        int sum = parent.values.length;
        for (int i = 0; i < rounds; i++) {
            sum += ((Parent) child).values.length;
            parent.values = new int[i + 3];
        }
        return sum;
    }

    static void replace(Holder holder, int size) {
        if (size > 5) {
            holder.child = new Child();
        }
        holder.child.values = new int[size];
    }

    static int writtenByACall(Holder holder, int rounds) {
        int sum = 0;
        for (int i = 0; i < rounds; i++) {
            sum += holder.child.values.length;
            replace(holder, i + 4);
        }
        return sum;
    }

    static int writtenInFinally(Holder holder, int rounds) {
        int sum = 0;
        for (int i = 0; i < rounds; i++) {
            try {
                sum += holder.child.values.length;
            } finally {
                holder.child.values = new int[i + 5];
            }
        }
        return sum;
    }

    static int narrowedFromInterface(Sized sized, int rounds) {
        int sum = sized.size();
        for (int i = 0; i < rounds; i++) {
            if (sized instanceof Full full) {
                sum += full.data.length;
            }
        }
        return sum;
    }

    static int calledOften(Box[] boxes, int index) {
        int sum = 0;
        for (int i = 0; i < boxes.length; i++) {
            sum += boxes[i].at(index);
        }
        return sum;
    }

    static int throwsFirst(Maybe maybe, int rounds) {
        int sum = 0;
        for (int i = 0; i < rounds; i++) {
            if (i == 0) {
                throw new IllegalStateException("first");
            }
            sum += maybe.box.values.length;
        }
        return sum;
    }

    static void show(String label, java.util.function.IntSupplier code) {
        try {
            System.out.println(label + ": " + code.getAsInt());
        } catch (RuntimeException thrown) {
            System.out.println(label + ": " + thrown);
        }
    }

    public static void main(String[] args) {
        show("no round", () -> initializes(0));
        show("three rounds", () -> initializes(3));

        Child child = new Child();
        show("same object", () -> writtenThroughAnother(child, child, 3));
        show("another object", () -> writtenThroughAnother(new Parent(), child, 3));
        show("a call", () -> writtenByACall(new Holder(), 4));
        show("finally", () -> writtenInFinally(new Holder(), 3));

        for (Sized sized : new Sized[] {new Empty(), new Full()}) {
            show("no round of " + sized.size(), () -> narrowedFromInterface(sized, 0));
            show("three rounds of " + sized.size(), () -> narrowedFromInterface(sized, 3));
        }

        Box box = new Box(7, 8);
        show("boxes", () -> calledOften(new Box[] {box, box}, 1));
        show("null before the index", () -> calledOften(new Box[] {box, null}, 1));
        show("null and a bad index", () -> calledOften(new Box[] {null, box}, -1));
        show("a bad index", () -> calledOften(new Box[] {box, null}, 5));

        show("an exception before the read", () -> throwsFirst(new Maybe(null), 2));
        show("no box, no round", () -> throwsFirst(new Maybe(null), 0));
    }
}
