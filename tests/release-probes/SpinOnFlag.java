// A loop on a flag another thread sets, with no blocking call.
public class SpinOnFlag {
    static volatile boolean done;

    public static void main(String[] args) {
        new Thread(() -> done = true).start();
        while (!done) {
        }
        System.out.println("seen");
    }
}
