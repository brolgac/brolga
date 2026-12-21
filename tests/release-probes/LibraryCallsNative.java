public class LibraryCallsNative {
    static class Task implements Runnable {
        public native void run();
    }
    public static void main(String[] args) { new Thread(new Task()).run(); }
}
