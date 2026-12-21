// Native methods that no call can run, so none of them is a finding.
public class NativesNotCalled {
    static native int unused();

    abstract static class Db {
        abstract int open();
    }

    static final class NativeDb extends Db {
        @Override
        native int open();

        native int close();
    }

    static final class JavaDb extends Db {
        @Override
        int open() {
            return 7;
        }
    }

    // The library calls `run`, which is not native.
    static final class Task implements Runnable {
        @Override
        public void run() {}

        native void helper();
    }

    // The only subclass overrides the native method.
    abstract static class Shape {
        native int sides();
    }

    static final class Square extends Shape {
        @Override
        int sides() {
            return 4;
        }
    }

    public static void main(String[] args) {
        new Thread(new Task()).run();
        Shape shape = new Square();
        System.out.println(shape.sides());
        // The receiver's type rules out `NativeDb`.
        JavaDb db = new JavaDb();
        System.out.println(db.open());
        // Native methods of the class library, which the runtime implements.
        Object o = new Object();
        System.out.println(o.hashCode() != 0);
        System.out.println(System.nanoTime() != 0);
    }
}
