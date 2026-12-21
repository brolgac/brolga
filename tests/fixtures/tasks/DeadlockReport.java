import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Programs whose threads all wait, for the deadlock report. The JVM waits for good, so only the
 * native side runs, except in the {@code sleeper} mode. The mode is the first argument:
 * - {@code monitors}: two threads each hold the lock the other wants, a thread and an unnamed
 *   thread park for good, and main joins one of the first two;
 * - {@code wait}, {@code ended}: main waits unnotified; in {@code ended} a thread returns first;
 * - {@code method}: main holds a lock a thread's synchronized method wants, and joins it with a
 *   time limit it never reaches;
 * - {@code join}: two virtual threads join each other, and main joins itself;
 * - {@code park}: a virtual thread parks for good, and main joins it;
 * - {@code exit}: a thread calls {@code System.exit} holding a lock the hook wants;
 * - {@code locks}: as {@code monitors}, with two {@code ReentrantLock}s, whose waiters park;
 * - {@code signal}: a worker holds a lock, prints "ready" and spins; once it is in its loop the
 *   test sends SIGTERM, which the loop's poll sees, and the hook says so and waits for it;
 * - {@code sleeper}: every thread but one is blocked, and the one that sleeps releases them all.
 */
public class DeadlockReport {
    static final class Left {
        synchronized void touch() {
            count++;
        }
    }

    static final class Right {
    }

    static final Left LEFT = new Left();
    static final Right RIGHT = new Right();
    static int count;
    static volatile boolean spin = true;
    static volatile boolean released;

    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "monitors" -> {
                Thread a = new Thread(() -> {
                    synchronized (LEFT) {
                        Thread.yield();
                        synchronized (RIGHT) {
                            count++;
                        }
                    }
                }, "a");
                Thread b = new Thread(() -> {
                    synchronized (RIGHT) {
                        Thread.yield();
                        synchronized (LEFT) {
                            count++;
                        }
                    }
                }, "b");
                a.start();
                b.start();
                new Thread(() -> {
                    LockSupport.park();
                }, "worker").start();
                new Thread(() -> {
                    LockSupport.park();
                }, "").start();
                a.join();
            }
            case "wait" -> {
                synchronized (LEFT) {
                    LEFT.wait();
                }
            }
            case "method" -> {
                Thread t = new Thread(() -> {
                    LEFT.touch();
                }, "t");
                synchronized (LEFT) {
                    t.start();
                    t.join();
                }
            }
            case "join" -> {
                Thread[] pair = new Thread[2];
                pair[0] = Thread.ofVirtual().name("x").unstarted(() -> join(pair[1]));
                pair[1] = Thread.ofVirtual().name("y").unstarted(() -> join(pair[0]));
                pair[0].start();
                pair[1].start();
                Thread.currentThread().join();
            }
            case "park" -> Thread.ofVirtual().name("parked").start(LockSupport::park).join();
            case "exit" -> {
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    synchronized (LEFT) {
                        count++;
                    }
                }, "hook"));
                Thread worker = new Thread(() -> {
                    synchronized (LEFT) {
                        System.exit(3);
                    }
                }, "worker");
                worker.start();
                worker.join();
            }
            case "locks" -> {
                ReentrantLock left = new ReentrantLock();
                ReentrantLock right = new ReentrantLock();
                Thread a = new Thread(() -> lockBoth(left, right), "a");
                Thread b = new Thread(() -> lockBoth(right, left), "b");
                a.start();
                b.start();
                a.join();
            }
            case "signal" -> {
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    System.out.println("hook starts");
                    synchronized (LEFT) {
                        count++;
                    }
                }, "hook"));
                Thread worker = new Thread(() -> {
                    synchronized (LEFT) {
                        System.out.println("ready");
                        while (spin) {
                            count++;
                        }
                    }
                }, "worker");
                worker.start();
                worker.join();
            }
            case "ended" -> {
                new Thread(() -> {
                    count++;
                }, "brief").start();
                synchronized (LEFT) {
                    LEFT.wait();
                }
            }
            case "sleeper" -> sleeper();
            default -> throw new IllegalArgumentException(args[0]);
        }
        System.out.println("never " + count);
    }

    /**
     * Blocks main in a join and three threads in a monitor entry, a wait and a park, while one
     * thread sleeps and then releases each.
     */
    static void sleeper() throws InterruptedException {
        Thread waiter = new Thread(() -> {
            synchronized (LEFT) {
                while (!released) {
                    try {
                        LEFT.wait();
                    } catch (InterruptedException e) {
                        System.out.println("interrupted");
                    }
                }
            }
        });
        Thread parker = new Thread(() -> {
            while (!released) {
                LockSupport.park();
            }
        });
        Thread entrant = new Thread(() -> {
            synchronized (RIGHT) {
                count++;
            }
        });
        Thread sleeping = new Thread(() -> {
            synchronized (RIGHT) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    System.out.println("interrupted");
                }
                released = true;
                synchronized (LEFT) {
                    LEFT.notifyAll();
                }
                LockSupport.unpark(parker);
            }
        });
        waiter.start();
        parker.start();
        sleeping.start();
        entrant.start();
        waiter.join();
        parker.join();
        entrant.join();
        sleeping.join();
        System.out.println("released " + count);
        System.exit(0);
    }

    static void lockBoth(ReentrantLock first, ReentrantLock second) {
        first.lock();
        Thread.yield();
        second.lock();
        count++;
    }

    static void join(Thread other) {
        try {
            other.join();
        } catch (InterruptedException e) {
            System.out.println("interrupted");
        }
    }
}
