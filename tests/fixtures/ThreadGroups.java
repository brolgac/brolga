public class ThreadGroups {
    private static final class NamedGroup extends ThreadGroup {
        NamedGroup(String name) {
            super(name);
        }
    }

    private static String masked(Thread thread) {
        return thread.toString().replaceAll("#\\d+", "#N");
    }

    private static ThreadGroup root(ThreadGroup group) {
        ThreadGroup current = group;
        while (current.getParent() != null) {
            current = current.getParent();
        }
        return current;
    }

    private static boolean containsThread(Thread[] list, int count, Thread target) {
        for (int i = 0; i < count; i++) {
            if (list[i] == target) {
                return true;
            }
        }
        return false;
    }

    private static final class OverrideThread extends Thread {
        OverrideThread(ThreadGroup group, Runnable task) {
            super(group, task);
        }

        @Override
        public StackTraceElement[] getStackTrace() {
            throw new AssertionError("override called");
        }
    }

    private static void failure(String label, Runnable action) {
        try {
            action.run();
        } catch (Throwable error) {
            System.out.println(label + ":" + error.getClass().getSimpleName() + ":"
                    + error.getMessage());
        }
    }

    public static void main(String[] args) throws Exception {
        ThreadGroup main = Thread.currentThread().getThreadGroup();
        ThreadGroup child = new ThreadGroup("child");
        ThreadGroup nested = new ThreadGroup(child, "nested");
        System.out.println(main.getName() + "/" + main.getParent().getName());
        System.out.println(child.getParent() == main);
        System.out.println(main.activeCount() + "/" + main.activeGroupCount());
        System.out.println(child.activeCount() + "/" + child.activeGroupCount());

        Thread a = new Thread(child, (Runnable) null);
        Thread b = new Thread(child, "b");
        Thread c = new Thread(child, (Runnable) null, "c");
        Thread d = new Thread(child, (Runnable) null, "d", 0);
        Thread e = new Thread(child, (Runnable) null, "e", 0, false);
        System.out.println(a.getThreadGroup() == child && b.getThreadGroup() == child
                && c.getThreadGroup() == child && d.getThreadGroup() == child
                && e.getThreadGroup() == child);
        System.out.println(child.activeCount());
        Thread[] threads = new Thread[2];
        System.out.println(main.enumerate(threads, false) + "/" + threads[0].getName());
        ThreadGroup[] groups = new ThreadGroup[3];
        System.out.println(main.enumerate(groups, false) + "/" + groups[0].getName());
        System.out.println(main.enumerate(groups) + "/" + groups[1].getName());
        System.out.println(child.enumerate(new Thread[0]));
        System.out.println(child.enumerate(new ThreadGroup[1]) + "/" + nested.getName());
        System.out.println(Thread.getAllStackTraces().containsKey(Thread.currentThread()));
        System.out.println(Thread.getAllStackTraces().get(Thread.currentThread()).length > 0);
        System.out.println(Thread.ofVirtual().unstarted(() -> {}).getThreadGroup() != null);
        System.out.println(new Thread((ThreadGroup) null, (Runnable) null).getThreadGroup() == main);

        failure("threads", () -> child.enumerate((Thread[]) null));
        failure("groups", () -> child.enumerate((ThreadGroup[]) null));
        failure("parent", () -> new ThreadGroup(null, "bad"));
        failure("name", () -> new Thread(child, (Runnable) null, null));

        c.start();
        c.join();
        System.out.println(c.getThreadGroup() == null);
        System.out.println(child.activeCount());

        Object lock = new Object();
        Thread waiting = new Thread(nested, () -> {
            try {
                synchronized (lock) {
                    lock.wait();
                }
            } catch (InterruptedException expected) {
                // The main thread releases this wait.
            }
        });
        waiting.start();
        while (waiting.getState() != Thread.State.WAITING) {
            Thread.yield();
        }
        System.out.println(child.activeCount() + "/" + main.activeCount());
        Thread[] live = new Thread[2];
        System.out.println(child.enumerate(live) + "/" + live[0].getThreadGroup().getName());
        System.out.println(child.enumerate(new Thread[2], false));
        System.out.println(Thread.getAllStackTraces().containsKey(waiting));
        Thread ordinary = new Thread(() -> {
            try {
                synchronized (lock) {
                    lock.wait();
                }
            } catch (InterruptedException expected) {
                // The main thread releases this wait.
            }
        });
        ordinary.start();
        while (ordinary.getState() != Thread.State.WAITING) {
            Thread.yield();
        }
        System.out.println(main.activeCount());
        Thread[] all = new Thread[4];
        int total = main.enumerate(all);
        boolean found = false;
        for (int i = 0; i < total; i++) {
            found |= all[i] == ordinary;
        }
        System.out.println(found);
        System.out.println(waiting.getStackTrace() != null);
        System.out.println(Thread.getAllStackTraces().get(waiting) != null);
        Thread virtual = Thread.ofVirtual().start(() -> {
            try {
                synchronized (lock) {
                    lock.wait();
                }
            } catch (InterruptedException expected) {
                // The main thread releases this wait.
            }
        });
        while (virtual.getState() != Thread.State.WAITING) {
            Thread.yield();
        }
        System.out.println(Thread.getAllStackTraces().containsKey(virtual));
        ThreadGroup virtualGroup = virtual.getThreadGroup();
        System.out.println(virtualGroup.getName() + "/" + virtualGroup.getParent().getName());
        System.out.println(virtualGroup.activeCount() + "/" + virtualGroup.enumerate(new Thread[10]));
        Thread[] fromRoot = new Thread[100];
        int rootCount = root(main).enumerate(fromRoot);
        System.out.println(containsThread(fromRoot, rootCount, virtual) + "/"
                + containsThread(fromRoot, rootCount, ordinary) + "/"
                + containsThread(fromRoot, rootCount, waiting));
        Thread overridden = new OverrideThread(nested, () -> {
            try {
                synchronized (lock) {
                    lock.wait();
                }
            } catch (InterruptedException expected) {
                // The main thread releases this wait.
            }
        });
        overridden.start();
        while (overridden.getState() != Thread.State.WAITING) {
            Thread.yield();
        }
        System.out.println(Thread.getAllStackTraces().get(overridden) != null);
        overridden.interrupt();
        overridden.join();
        virtual.interrupt();
        virtual.join();
        ordinary.interrupt();
        ordinary.join();
        waiting.interrupt();
        waiting.join();
        System.out.println(child.activeCount());
        System.out.println(Thread.getAllStackTraces().containsKey(waiting));

        System.out.println(main.toString());
        System.out.println(child.toString());
        NamedGroup named = new NamedGroup("named");
        System.out.println(named.toString());
        System.out.println(new ThreadGroup(null).toString());
        System.out.println(masked(new Thread(named, "t-x")));

        Thread maker = Thread.startVirtualThread(() -> {
            ThreadGroup vg = Thread.currentThread().getThreadGroup();
            System.out.println("maker:" + vg.activeCount() + "/" + vg.enumerate(new Thread[4]));
            System.out.println(new ThreadGroup("under-v").getParent().getName());

            Thread pNull = new Thread((ThreadGroup) null, () -> {}, "p-null", 0, false);
            System.out.println(pNull.getThreadGroup().getName() + "/" + masked(pNull));
            Thread pBuilder = Thread.ofPlatform().name("p-builder")
                    .inheritInheritableThreadLocals(false).unstarted(() -> {});
            System.out.println(pBuilder.getThreadGroup().getName() + "/" + masked(pBuilder));
            Thread pExplicit = new Thread(child, "p-explicit");
            System.out.println(pExplicit.getThreadGroup().getName() + "/" + masked(pExplicit));

            Thread p1 = new Thread(() -> {
                Thread current = Thread.currentThread();
                ThreadGroup p1Group = current.getThreadGroup();
                System.out.println("p1:" + p1Group.getName() + "/" + masked(current));
                System.out.println(current.getUncaughtExceptionHandler() == p1Group);
                System.out.println(p1Group.activeCount() + "/" + p1Group.enumerate(new Thread[4]));
                Thread[] listed = new Thread[4];
                int n = p1Group.enumerate(listed);
                System.out.println(n == 1 && listed[0] == current);
                System.out.println(Thread.getAllStackTraces().containsKey(current));

                Thread p2 = new Thread("p2");
                System.out.println(p2.getThreadGroup().getName() + "/" + masked(p2));
                Thread p2Null = new Thread((ThreadGroup) null, () -> {}, "p2-null", 0, false);
                System.out.println(p2Null.getThreadGroup().getName() + "/" + masked(p2Null));
                Thread p2Builder = Thread.ofPlatform().name("p2-builder")
                        .inheritInheritableThreadLocals(false).unstarted(() -> {});
                System.out.println(p2Builder.getThreadGroup().getName() + "/" + masked(p2Builder));
            }, "p1");
            System.out.println(p1.getThreadGroup().getName() + "/" + masked(p1));
            p1.start();
            try {
                p1.join();
            } catch (InterruptedException unexpected) {
                throw new AssertionError(unexpected);
            }
            System.out.println((p1.getThreadGroup() == null) + "/" + masked(p1));
            System.out.println("after:" + vg.activeCount() + "/" + vg.enumerate(new Thread[4]));

            Thread pExplicitRunner = new Thread(child, () -> {
                Thread fromExplicit = new Thread("p-from-exp");
                System.out.println(fromExplicit.getThreadGroup().getName() + "/"
                        + masked(fromExplicit));
            }, "p-exp-run");
            pExplicitRunner.start();
            try {
                pExplicitRunner.join();
            } catch (InterruptedException unexpected) {
                throw new AssertionError(unexpected);
            }
        });
        maker.join();
    }
}
