// The purity rule bounds the work an initializer run before main may do. A small table stays
// pure; a large array and a chain of helpers that each call the next twice go over the bound and
// are initialized at first use instead. Either way the program prints what the JVM prints.
public class ClassInitBounds {
    static class Small {
        static final int[] TABLE = new int[16];
    }

    static class Large {
        static final long[] TABLE = new long[1 << 16];
    }

    static class Doubling {
        static final int VALUE = h0();

        static int h0() {
            return h1() + h1();
        }

        static int h1() {
            return h2() + h2();
        }

        static int h2() {
            return h3() + h3();
        }

        static int h3() {
            return h4() + h4();
        }

        static int h4() {
            return h5() + h5();
        }

        static int h5() {
            return h6() + h6();
        }

        static int h6() {
            return h7() + h7();
        }

        static int h7() {
            return h8() + h8();
        }

        static int h8() {
            return h9() + h9();
        }

        static int h9() {
            return h10() + h10();
        }

        static int h10() {
            return h11() + h11();
        }

        static int h11() {
            return h12() + h12();
        }

        static int h12() {
            return 1;
        }
    }

    public static void main(String[] args) {
        System.out.println("small " + Small.TABLE.length);
        System.out.println("large " + Large.TABLE.length);
        System.out.println("doubling " + Doubling.VALUE);
    }
}
