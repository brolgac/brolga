import java.util.function.IntSupplier;

// Which method a call selects when package-private methods, abstract classes and interfaces
// changed after their users were compiled. Each line names the call and prints its result or
// the error the JVM throws. Each interface call that throws IllegalAccessError comes before any
// call to the same method that succeeds, because once a successful call has resolved the
// method in this class, HotSpot throws that error without a message.
public class SlotSelection {
    static void show(String label, IntSupplier call) {
        try {
            System.out.println(label + ": " + call.getAsInt());
        } catch (Throwable t) {
            System.out.println(label + ": " + t);
        }
    }

    // B1.m cannot override the package-private A1.m, but it does override I1.m.
    static void interfaceAlias() {
        show("1a I1.m on A1", () -> ((p.I1) new p.A1()).m());
        show("1a I1.m on B1", () -> ((p.I1) new q.B1()).m());
        show("1a A1.m on B1", () -> p.Calls.a1(new q.B1()));
        show("1a B1.m on B1", () -> new q.B1().m());
    }

    // S2 meets I2.m first; A2.m overrides it from package p, B2.m from package q.
    static void inheritedInterfaceSlot() {
        show("1b I2.m on A2", () -> ((p.I2) new p.A2()).m());
        show("1b A2.m on A2", () -> p.Calls.a2(new p.A2()));
        show("1b A2.m on B2", () -> p.Calls.a2(new q.B2()));
        show("1b I2.m on B2", () -> ((p.I2) new q.B2()).m());
        show("1b S2 as I2 on B2", () -> ((p.I2) (p.S2) new q.B2()).m());
    }

    // Every I4.m call runs on D4; C4's package-private m is never called through I4 here.
    static void uncalledAccessEntry() {
        new C4();
        I4 i = new D4();
        show("3 I4.m on C4", () -> ((I4) new C4()).m());
        show("3 I4.m on D4", () -> i.m());
    }

    static void abstractAllocation() {
        show("4 new A5", Make5::a);
        show("4 A5::new", Make5::ref);
        show("4 A5::new again", Make5::ref);
        show("4 new K5", Make5::k);
    }

    static void accessBeforeAbstract() {
        show("5 I6.m on C6", () -> ((I6) new C6()).m());
        show("5 A6.m on C6", () -> new C6().m());
    }

    static void deepConflict() {
        show("7 C7.m", () -> new C7().m());
    }

    public static void main(String[] args) {
        interfaceAlias();
        inheritedInterfaceSlot();
        uncalledAccessEntry();
        abstractAllocation();
        accessBeforeAbstract();
        deepConflict();
    }
}
