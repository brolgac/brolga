/**
 * Methods that can switch to another thread and methods that cannot, for the compiler's proof of
 * which cannot. A switching method yields, takes a monitor or can wait for a class another thread
 * initializes, itself or through what it calls.
 */
public class TaskNoSwitch {
    interface Shape {
        int area();
    }

    static class Square implements Shape {
        int side = 3;

        public int area() {
            return side * side;
        }
    }

    static class Dot implements Shape {
        public int area() {
            return 1;
        }
    }

    abstract static class Step {
        abstract int run(int x);
    }

    static class Add extends Step {
        int run(int x) {
            return x + 1;
        }
    }

    static class Pause extends Step {
        int run(int x) {
            Tasks.yieldNow();
            return x;
        }
    }

    interface Action {
        void act();
    }

    static int initialized;

    static class Quiet {
        static int value;

        static {
            initialized++;
            value = 10;
        }
    }

    static class Slow {
        static int value;

        static {
            Tasks.yieldNow();
            value = 20;
        }
    }

    static class Child extends Slow {
        static int own;

        static {
            initialized++;
            own = 30;
        }
    }

    static int sum(int[] values) {
        int total = 0;
        for (int v : values) {
            total += v;
        }
        return total;
    }

    static int fib(int n) {
        return n < 2 ? n : fib(n - 1) + fib(n - 2);
    }

    static int area(Shape shape) {
        return shape.area();
    }

    static int quietInit() {
        return Quiet.value;
    }

    static void direct() {
        Tasks.yieldNow();
    }

    static void indirect() {
        direct();
    }

    static int dispatched(Step step, int x) {
        return step.run(x);
    }

    static int locked(Object lock) {
        synchronized (lock) {
            return 4;
        }
    }

    static synchronized int lockedMethod() {
        return 5;
    }

    static void perform(Action action) {
        action.act();
    }

    static int slowInit() {
        return Slow.value;
    }

    static int childInit() {
        return Child.own;
    }

    public static void main(String[] args) {
        Tasks.start(() -> {
            for (int i = 0; i < 100; i++) {
                Tasks.yieldNow();
            }
            System.out.println("other done");
        });
        System.out.println(sum(new int[] {1, 2, 3}) + " " + fib(12));
        System.out.println(area(new Square()) + " " + area(new Dot()));
        System.out.println(quietInit() + " " + initialized);
        direct();
        indirect();
        System.out.println(dispatched(new Add(), 1) + " " + dispatched(new Pause(), 1));
        System.out.println(locked(new Object()) + " " + lockedMethod());
        perform(() -> Tasks.yieldNow());
        Tasks.start(() -> System.out.println("other reads " + slowInit()));
        System.out.println(childInit() + " " + slowInit() + " " + initialized);
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
    }
}
