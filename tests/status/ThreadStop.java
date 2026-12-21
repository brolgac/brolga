/** Not planned: {@code Thread.stop} throws in the JDK, and {@code suspend} and {@code resume} are gone. */
public class ThreadStop {
    @SuppressWarnings("removal")
    public static void main(String[] args) {
        Thread.currentThread().stop();
    }
}
