// A receiver that lost its interface fails the check inside synchronized code. The error leaves
// through the monitor exit, so neither lock stays held. `holdsLock` makes the program track
// monitors, which wraps the synchronized method.
public class SyncSkewedReceiver {
    private final Object lock = new Object();

    synchronized String viaMethod(Greets greets) {
        return greets.greet();
    }

    String viaBlock(Greets greets) {
        synchronized (lock) {
            return greets.greet();
        }
    }

    static Greets pick(int n) {
        if (n > 0) {
            return new Other();
        }
        return new Greeter();
    }

    public static void main(String[] args) {
        SyncSkewedReceiver s = new SyncSkewedReceiver();
        Greets skewed = pick(args.length);
        try {
            System.out.println(s.viaMethod(skewed));
        } catch (IncompatibleClassChangeError e) {
            System.out.println("method: " + e.getMessage());
        }
        System.out.println("method lock held: " + Thread.holdsLock(s));
        try {
            System.out.println(s.viaBlock(skewed));
        } catch (IncompatibleClassChangeError e) {
            System.out.println("block: " + e.getMessage());
        }
        System.out.println("block lock held: " + Thread.holdsLock(s.lock));
        System.out.println(s.viaMethod(new Other()) + " " + s.viaBlock(new Other()));
    }
}
