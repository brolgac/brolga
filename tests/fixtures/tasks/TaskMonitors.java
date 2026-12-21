import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Monitors exclude each other across switches. Each critical section reads a counter, yields
 * while it holds the lock, and writes the counter back, so a lock that fails to exclude loses
 * updates. The locks are synchronized instance and static methods, explicit blocks on
 * {@code this}, a class literal, a lock-only local, an array and a large object. Exceptions
 * leave every kind of section, caught inside and outside the lock, and the lock is free
 * afterwards. Output follows causal order only, never the order of hand-off.
 */
public class TaskMonitors {
    static final int TASKS = 4;
    static final int ROUNDS = 3;
    static final Object plain = new Object();
    static final int[] array = new int[4];
    static final long[] large = new long[100_000];

    static int staticCount;
    static int literalCount;
    static int plainCount;
    static int arrayCount;
    static int largeCount;
    int instanceCount;

    synchronized void bumpMethod() {
        int c = instanceCount;
        Tasks.yieldNow();
        instanceCount = c + 1;
    }

    void bumpBlock() {
        synchronized (this) {
            int c = instanceCount;
            Tasks.yieldNow();
            instanceCount = c + 1;
        }
    }

    static synchronized void bumpStatic() {
        int c = staticCount;
        Tasks.yieldNow();
        staticCount = c + 1;
    }

    /** The same monitor as {@link #bumpStatic}, through the class literal. */
    static void bumpStaticByLiteral() {
        synchronized (TaskMonitors.class) {
            int c = staticCount;
            Tasks.yieldNow();
            staticCount = c + 1;
        }
    }

    static void bumpLiteral() {
        synchronized (String.class) {
            int c = literalCount;
            Tasks.yieldNow();
            literalCount = c + 1;
        }
    }

    static void bumpPlain() {
        synchronized (plain) {
            int c = plainCount;
            Tasks.yieldNow();
            plainCount = c + 1;
        }
    }

    static void bumpArray() {
        synchronized (array) {
            int c = arrayCount;
            Tasks.yieldNow();
            arrayCount = c + 1;
        }
    }

    static void bumpLarge() {
        synchronized (large) {
            int c = largeCount;
            Tasks.yieldNow();
            largeCount = c + 1;
        }
    }

    /** A lock nobody else can see: it excludes nothing, and entering it never blocks. */
    static int lockOnlyLocal() {
        Object mine = new Object();
        synchronized (mine) {
            Tasks.yieldNow();
            return 1;
        }
    }

    synchronized void throwInMethod(int kind) {
        Tasks.yieldNow();
        switch (kind) {
            case 0 -> throw new IllegalStateException("explicit");
            case 1 -> {
                String s = kind == 1 ? null : "x";
                s.length();
            }
            default -> recurse(0);
        }
    }

    static synchronized void throwInStatic() {
        Tasks.yieldNow();
        throw new UnsupportedOperationException("static");
    }

    synchronized int recurse(int depth) {
        return recurse(depth + 1) + 1;
    }

    void catchInside() {
        synchronized (plain) {
            try {
                Tasks.yieldNow();
                throw new IllegalArgumentException("inside");
            } catch (IllegalArgumentException e) {
                plainCount += 100;
            }
        }
    }

    void catchOutside() {
        try {
            synchronized (plain) {
                Tasks.yieldNow();
                throw new IllegalArgumentException("outside");
            }
        } catch (IllegalArgumentException e) {
            plainCount += 100;
        }
    }

    public static void main(String[] args) {
        TaskMonitors shared = new TaskMonitors();
        int[] locals = new int[1];
        for (int t = 0; t < TASKS; t++) {
            Tasks.start(() -> {
                for (int r = 0; r < ROUNDS; r++) {
                    shared.bumpMethod();
                    shared.bumpBlock();
                    bumpStatic();
                    bumpStaticByLiteral();
                    bumpLiteral();
                    bumpPlain();
                    bumpArray();
                    bumpLarge();
                    locals[0] += lockOnlyLocal();
                }
            });
        }
        await();
        int n = TASKS * ROUNDS;
        System.out.println("instance " + shared.instanceCount + " of " + 2 * n);
        System.out.println("static " + staticCount + " of " + 2 * n);
        System.out.println("literal " + literalCount + " plain " + plainCount + " array "
                + arrayCount + " large " + largeCount + " of " + n);
        System.out.println("lock-only " + locals[0]);

        List<String> outcomes = new ArrayList<>();
        for (int kind = 0; kind < 3; kind++) {
            int k = kind;
            Tasks.start(() -> {
                try {
                    shared.throwInMethod(k);
                } catch (StackOverflowError e) {
                    outcomes.add("method threw StackOverflowError");
                } catch (RuntimeException e) {
                    outcomes.add("method threw " + e.getClass().getSimpleName());
                }
            });
        }
        Tasks.start(() -> {
            try {
                throwInStatic();
            } catch (UnsupportedOperationException e) {
                outcomes.add("static threw " + e.getMessage());
            }
        });
        for (int t = 0; t < 2; t++) {
            Tasks.start(shared::catchInside);
            Tasks.start(shared::catchOutside);
        }
        await();
        Collections.sort(outcomes);
        outcomes.forEach(System.out::println);
        System.out.println("caught " + (plainCount - n));
        System.out.println("free " + Thread.holdsLock(shared) + " " + Thread.holdsLock(plain)
                + " " + Thread.holdsLock(TaskMonitors.class));
        synchronized (shared) {
            synchronized (TaskMonitors.class) {
                System.out.println("held " + Thread.holdsLock(shared) + " "
                        + Thread.holdsLock(TaskMonitors.class) + " " + Thread.holdsLock(plain));
            }
        }
    }

    static void await() {
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
    }
}
