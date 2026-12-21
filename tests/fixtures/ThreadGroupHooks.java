public class ThreadGroupHooks {
    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Thread current = Thread.currentThread();
            System.out.println(current.getThreadGroup().getName());
            System.out.println(Thread.getAllStackTraces().containsKey(current));
        }));
    }
}
