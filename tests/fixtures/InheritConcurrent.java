import java.util.ArrayList;
import java.util.List;

/**
 * Inheritable values set, changed and removed by threads that take turns. Each thread's value
 * stays its own across switches, and a child copies its parent's value when the child is
 * constructed, not when it starts. A shared turn counter orders every step, so the output is fixed.
 */
public class InheritConcurrent {
    static final InheritableThreadLocal<String> NAME = new InheritableThreadLocal<>() {
        @Override
        protected String childValue(String parent) {
            return parent == null ? null : parent + "+";
        }
    };
    static final InheritableThreadLocal<List<String>> LOG = new InheritableThreadLocal<>();

    static volatile int turn;

    static void await(int step) {
        while (turn != step) {
            Thread.yield();
        }
    }

    static void say(String what) {
        System.out.println(turn + " " + Thread.currentThread().getName() + " " + what + ": " + NAME.get());
        turn++;
    }

    static Thread child(String name, int step, int later) {
        return Thread.ofVirtual().name(name).unstarted(() -> {
            await(step);
            say("child sees");
            NAME.set(name + "-own");
            await(later);
            say("child kept");
        });
    }

    public static void main(String[] args) throws Exception {
        List<String> log = new ArrayList<>();
        LOG.set(log);
        Thread main = Thread.ofVirtual().name("root").start(() -> {
            NAME.set("root");
            List<Thread> started = new ArrayList<>();
            Thread a = Thread.ofVirtual().name("a").unstarted(() -> {
                await(1);
                say("inherited");
                NAME.set("a1");
                Thread early = child("a-early", 3, 102);
                started.add(early);
                early.start();
                await(2);
                say("set");
                NAME.set("a2");
                Thread late = child("a-late", 5, 103);
                started.add(late);
                late.start();
                await(4);
                say("changed");
                NAME.remove();
                Thread none = child("a-none", 7, 104);
                started.add(none);
                none.start();
                await(6);
                say("removed");
                await(101);
                say("still removed");
            });
            Thread b = Thread.ofVirtual().name("b").unstarted(() -> {
                await(8);
                say("inherited");
                NAME.set("b1");
                await(100);
                say("kept across a's changes");
            });
            NAME.set("root-later");
            a.start();
            b.start();
            await(0);
            say("root changed after making a and b");
            await(9);
            say("root kept");
            turn = 100;
            await(105);
            for (Thread t : started) {
                try {
                    t.join();
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            }
            try {
                a.join();
                b.join();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            System.out.println("a value without childValue is shared by identity: " + (LOG.get() == log));
        });
        main.join();
    }
}
