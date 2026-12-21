// Five classes that implement I alternate with four that do not, so the implementers span more
// subtype id ranges than a call site tests inline.

public class InterfaceReceiverRanges {
    interface I { default int value() { return 7; } }
    static class A0 implements I {}
    static class A1 {}
    static class A2 implements I {}
    static class A3 {}
    static class A4 implements I {}
    static class A5 {}
    static class A6 implements I {}
    static class A7 {}
    static class A8 implements I {}
    static I held;

    public static void main(String[] args) {
        Object[] all = {new A0(), new A1(), new A2(), new A3(), new A4(), new A5(), new A6(), new A7(), new A8()};
        held = (I) all[args.length == 0 ? 8 : 0];
        System.out.println(held.value());
    }
}
