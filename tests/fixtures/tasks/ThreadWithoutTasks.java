/**
 * A program that uses {@code Thread} but starts no thread, registers no hook and never asks who
 * holds a monitor: it runs with one thread and links none of the scheduler.
 */
public class ThreadWithoutTasks {
    public static void main(String[] args) throws InterruptedException {
        Thread main = Thread.currentThread();
        System.out.println(main.getName());
        main.interrupt();
        System.out.println("interrupted " + Thread.interrupted() + " then " + Thread.interrupted());
        Thread.sleep(1);
        System.out.println("same " + (Thread.currentThread() == main));
    }
}
