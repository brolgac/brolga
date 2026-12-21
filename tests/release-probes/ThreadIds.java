// The ids and names a program's own threads get.
public class ThreadIds {
    public static void main(String[] args) {
        Thread thread = new Thread(() -> {});
        System.out.println("main " + Thread.currentThread().threadId());
        System.out.println("first " + thread.threadId());
        System.out.println(thread);
    }
}
