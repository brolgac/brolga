public class ThreadGroupHandlerPriority {
    private static final class HandlingGroup extends ThreadGroup {
        HandlingGroup(String name) {
            super(name);
        }

        @Override
        public void uncaughtException(Thread thread, Throwable error) {
            System.out.println("group " + error.getMessage());
        }
    }

    private static void run(Thread thread) throws InterruptedException {
        thread.start();
        thread.join();
    }

    public static void main(String[] args) throws Exception {
        HandlingGroup group = new HandlingGroup("handled");
        Thread own = new Thread(group, () -> {
            throw new IllegalStateException("own");
        }, "own");
        Thread.UncaughtExceptionHandler handler = (thread, error) ->
                System.out.println("own " + error.getMessage());
        own.setUncaughtExceptionHandler(handler);
        System.out.println(own.getUncaughtExceptionHandler() == handler);
        run(own);
        System.out.println(own.getUncaughtExceptionHandler() == null);

        Thread.setDefaultUncaughtExceptionHandler((thread, error) ->
                System.out.println("default " + error.getMessage()));
        ThreadGroup plain = new ThreadGroup("plain");
        run(new Thread(plain, () -> {
            throw new IllegalArgumentException("plain");
        }, "plain"));
    }
}
