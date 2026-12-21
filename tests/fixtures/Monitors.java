// `synchronized` blocks and methods in a one-thread program: monitors only check for null.

public class Monitors {
    private int count;
    private static int staticCount;
    private final Object lock = new Object();

    synchronized void bump() {
        count++;
    }

    static synchronized void bumpStatic() {
        staticCount++;
    }

    int nested() {
        synchronized (lock) {
            synchronized (this) {
                synchronized (lock) {
                    count += 10;
                }
            }
        }
        return count;
    }

    int throwsInside() {
        try {
            synchronized (lock) {
                count += 100;
                if (count > 0) {
                    throw new IllegalStateException("inside");
                }
                count = -1;
            }
        } catch (IllegalStateException e) {
            System.out.println("caught " + e.getMessage());
        }
        synchronized (lock) {
            count++;
        }
        return count;
    }

    static String lockOn(Object target) {
        try {
            synchronized (target) {
                return "locked";
            }
        } catch (NullPointerException e) {
            return "NullPointerException";
        }
    }

    static int returnFromInside(int x) {
        synchronized (Monitors.class) {
            if (x > 3) {
                return x * 2;
            }
        }
        return -x;
    }

    public static void main(String[] args) {
        Monitors m = new Monitors();
        for (int i = 0; i < 5; i++) {
            m.bump();
            bumpStatic();
        }
        System.out.println(m.count + " " + staticCount);
        System.out.println(m.nested());
        System.out.println(m.throwsInside());
        System.out.println(lockOn("text"));
        System.out.println(lockOn(new int[1]));
        System.out.println(lockOn(null));
        System.out.println(returnFromInside(5) + " " + returnFromInside(2));
    }
}
