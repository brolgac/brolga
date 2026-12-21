/** Calls two methods that {@code RewriteLocks} replaces with ones whose monitors do not balance. */
public class UnbalancedMonitors {
    public static void main(String[] args) {
        try {
            Locks.enterOnly(new Object());
            System.out.println("enter only: returned");
        } catch (IllegalMonitorStateException e) {
            System.out.println("enter only: threw");
        }
        try {
            Locks.exitOnly(new Object());
            System.out.println("exit only: returned");
        } catch (IllegalMonitorStateException e) {
            System.out.println("exit only: threw");
        }
    }
}

class Locks {
    static void enterOnly(Object o) {}

    static void exitOnly(Object o) {}
}
