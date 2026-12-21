package java.lang;

import brolga.internal.Scheduler;

/** A named hierarchy of platform threads. */
public class ThreadGroup implements Thread.UncaughtExceptionHandler {
    private static final ThreadGroup SYSTEM = new ThreadGroup(null, "system", true);
    private static final ThreadGroup MAIN = new ThreadGroup(SYSTEM, "main", true);
    private static final ThreadGroup VIRTUAL = new ThreadGroup(SYSTEM, "VirtualThreads", true);

    private final ThreadGroup parent;
    private final String name;
    private ThreadGroup[] groups = new ThreadGroup[2];
    private int groupCount;

    private ThreadGroup(ThreadGroup parent, String name, boolean root) {
        this.parent = parent;
        this.name = name;
        if (parent != null) {
            parent.add(this);
        }
    }

    public ThreadGroup(String name) {
        this(currentGroup(), name);
    }

    public ThreadGroup(ThreadGroup parent, String name) {
        if (parent == null) {
            throw new NullPointerException(
                    "Cannot read field \"maxPriority\" because \"parent\" is null");
        }
        this.parent = parent;
        this.name = name;
        parent.add(this);
    }

    static ThreadGroup mainGroup() {
        return MAIN;
    }

    static ThreadGroup virtualGroup() {
        return VIRTUAL;
    }

    static ThreadGroup currentGroup() {
        return Thread.currentThread().getThreadGroup();
    }

    private void add(ThreadGroup child) {
        if (groupCount == groups.length) {
            ThreadGroup[] grown = new ThreadGroup[groups.length * 2];
            System.arraycopy(groups, 0, grown, 0, groupCount);
            groups = grown;
        }
        groups[groupCount++] = child;
    }

    public final String getName() {
        return name;
    }

    public final ThreadGroup getParent() {
        return parent;
    }

    public int activeCount() {
        int count = 0;
        Thread current = Thread.currentThread();
        boolean seen = false;
        long slots = Scheduler.liveThreadSlots();
        for (long i = 0; i < slots; i++) {
            Thread thread = Scheduler.liveThreadSlot(i);
            if (thread == current) {
                seen = true;
            }
            if (thread != null && thread.isAlive() && !thread.isVirtual()
                    && contains(thread.getThreadGroup(), true)) {
                count++;
            }
        }
        if (!seen && !current.isVirtual() && contains(current.getThreadGroup(), true)) {
            count++;
        }
        return count;
    }

    public int activeGroupCount() {
        int count = groupCount;
        for (int i = 0; i < groupCount; i++) {
            count += groups[i].activeGroupCount();
        }
        return count;
    }

    public int enumerate(Thread[] list) {
        return enumerate(list, true);
    }

    public int enumerate(Thread[] list, boolean recurse) {
        if (list == null) {
            throw new NullPointerException();
        }
        int count = 0;
        Thread current = Thread.currentThread();
        boolean seen = false;
        long slots = Scheduler.liveThreadSlots();
        for (long i = 0; i < slots; i++) {
            Thread thread = Scheduler.liveThreadSlot(i);
            if (thread == current) {
                seen = true;
            }
            if (thread != null && thread.isAlive() && !thread.isVirtual()
                    && contains(thread.getThreadGroup(), recurse) && count < list.length) {
                list[count++] = thread;
            }
        }
        if (!seen && !current.isVirtual() && contains(current.getThreadGroup(), recurse)
                && count < list.length) {
            list[count++] = current;
        }
        return count;
    }

    private boolean contains(ThreadGroup group, boolean recurse) {
        for (ThreadGroup candidate = group; candidate != null;
                candidate = recurse ? candidate.parent : null) {
            if (candidate == this) {
                return true;
            }
        }
        return false;
    }

    public int enumerate(ThreadGroup[] list) {
        return enumerate(list, true);
    }

    public int enumerate(ThreadGroup[] list, boolean recurse) {
        if (list == null) {
            throw new NullPointerException();
        }
        return enumerateGroups(list, 0, recurse);
    }

    private int enumerateGroups(ThreadGroup[] list, int offset, boolean recurse) {
        for (int i = 0; i < groupCount && offset < list.length; i++) {
            list[offset++] = groups[i];
        }
        if (recurse) {
            for (int i = 0; i < groupCount && offset < list.length; i++) {
                offset = groups[i].enumerateGroups(list, offset, true);
            }
        }
        return offset;
    }

    @Override
    public void uncaughtException(Thread thread, Throwable error) {
        if (parent != null) {
            parent.uncaughtException(thread, error);
        } else {
            Thread.UncaughtExceptionHandler handler = Thread.getDefaultUncaughtExceptionHandler();
            if (handler != null) {
                handler.uncaughtException(thread, error);
            } else {
                System.err.print("Exception in thread \"" + thread.getName() + "\" ");
                error.printStackTrace(System.err);
            }
        }
    }

    @Override
    public String toString() {
        return getClass().getName() + "[name=" + getName() + ",maxpri=10]";
    }
}
