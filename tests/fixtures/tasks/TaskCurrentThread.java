/**
 * Each task has a thread of its own. A task's thread is an unnamed virtual daemon, distinct from
 * main's and from every other task's, and stays the same object across suspensions. An
 * interrupt of one task's thread stays with that task. Each task records what it saw, and main
 * prints it once both have ended. The JVM side runs main on a virtual thread, so main's
 * {@code isVirtual} and {@code isDaemon} are not compared.
 */
public class TaskCurrentThread {
    public static void main(String[] args) {
        Thread main = Thread.currentThread();
        System.out.println("main [" + main.getName() + "]");
        Thread[] threads = new Thread[2];
        StringBuilder first = new StringBuilder();
        StringBuilder second = new StringBuilder();
        Tasks.start(() -> {
            Thread mine = Thread.currentThread();
            threads[0] = mine;
            first.append("task [").append(mine.getName()).append("] virtual=")
                    .append(mine.isVirtual()).append(" daemon=").append(mine.isDaemon())
                    .append(" main=").append(mine == main);
            Tasks.yieldNow();
            first.append(", same after a yield ").append(mine == Thread.currentThread());
            synchronized (TaskCurrentThread.class) {
                Tasks.yieldNow();
            }
            first.append(", same after a lock ").append(mine == Thread.currentThread());
            mine.interrupt();
            Tasks.yieldNow();
            first.append(", interrupt kept ").append(Thread.interrupted());
        });
        Tasks.start(() -> {
            Thread mine = Thread.currentThread();
            threads[1] = mine;
            Tasks.yieldNow();
            Tasks.yieldNow();
            second.append("second interrupted ").append(mine.isInterrupted())
                    .append(", same ").append(mine == Thread.currentThread());
        });
        Tasks.yieldNow();
        synchronized (TaskCurrentThread.class) {
            Tasks.yieldNow();
        }
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
        System.out.println(first);
        System.out.println(second);
        System.out.println("tasks share a thread " + (threads[0] == threads[1]));
        System.out.println("main still main " + (Thread.currentThread() == main)
                + ", interrupted " + main.isInterrupted());
    }
}
