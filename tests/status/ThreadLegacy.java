public class ThreadLegacy {
    static void suspend(Thread thread) {
        thread.suspend();
    }

    static void resume(Thread thread) {
        thread.resume();
    }

    public static void main(String[] args) {
        Thread current = Thread.currentThread();
        suspend(current);
        resume(current);
    }
}
