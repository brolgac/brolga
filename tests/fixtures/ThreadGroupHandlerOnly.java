public class ThreadGroupHandlerOnly {
    private static final class HandlingGroup extends ThreadGroup {
        HandlingGroup(String name) {
            super(name);
        }

        @Override
        public void uncaughtException(Thread thread, Throwable error) {
            System.out.println("group " + thread.getName() + ": " + error.getMessage());
        }
    }

    private static void run(Thread thread) throws InterruptedException {
        thread.start();
        thread.join();
    }

    public static void main(String[] args) throws Exception {
        HandlingGroup parent = new HandlingGroup("handled");
        Thread direct = new Thread(parent, () -> {
            throw new IllegalStateException("direct");
        }, "direct");
        System.out.println(direct.getUncaughtExceptionHandler() == parent);
        run(direct);

        ThreadGroup child = new ThreadGroup(parent, "child");
        Thread nested = new Thread(child, () -> {
            throw new IllegalArgumentException("nested");
        }, "nested");
        System.out.println(nested.getUncaughtExceptionHandler() == child);
        run(nested);
    }
}
