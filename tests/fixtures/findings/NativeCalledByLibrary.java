// Native methods that only the class library calls. `Thread.run` calls the task, and
// `println` calls `toString`.
public class NativeCalledByLibrary {
    static final class NativeTask implements Runnable {
        @Override
        public native void run();
    }

    static final class NativeName {
        @Override
        public native String toString();
    }

    public static void main(String[] args) {
        new Thread(new NativeTask()).run();
        System.out.println(new NativeName());
    }
}
