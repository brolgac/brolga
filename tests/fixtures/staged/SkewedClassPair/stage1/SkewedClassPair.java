/** Comparisons of {@code getClass()} on receivers that are good, not of their declared type or null. */
public class SkewedClassPair {
    static Kind good = new Good();
    static Kind lost = new Item();
    static Kind none;
    /** Which receivers were read, in order. */
    static int ran;

    static Kind first(Kind value) {
        ran = ran * 10 + 1;
        return value;
    }

    static Kind second(Kind value) {
        ran = ran * 10 + 2;
        return value;
    }

    static Object firstObject(Object value) {
        ran = ran * 10 + 1;
        return value;
    }

    static Object secondObject(Object value) {
        ran = ran * 10 + 2;
        return value;
    }

    static boolean interfaces(Kind a, Kind b) {
        return first(a)
                        .getClass()
                == second(b)
                        .getClass();
    }

    static boolean interfaceThenVirtual(Kind a, Object b) {
        return first(a)
                        .getClass()
                == secondObject(b)
                        .getClass();
    }

    static boolean virtualThenInterface(Object a, Kind b) {
        return firstObject(a)
                        .getClass()
                == second(b)
                        .getClass();
    }

    static boolean literalFirst(Kind a) {
        return Good.class
                == first(a)
                        .getClass();
    }

    static boolean literalSecond(Kind a) {
        return first(a)
                        .getClass()
                == Good.class;
    }

    static Kind value(int index) {
        if (index == 0) {
            return good;
        }
        if (index == 1) {
            return lost;
        }
        return none;
    }

    static void report(Throwable thrown) {
        StackTraceElement top = thrown.getStackTrace()[0];
        System.out.println(
                thrown.getClass().getName() + " in " + top.getMethodName() + " line " + top.getLineNumber());
        if (thrown instanceof IncompatibleClassChangeError) {
            System.out.println(thrown.getMessage());
        }
    }

    public static void main(String[] args) {
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                System.out.println("receivers " + i + " " + j);
                ran = 0;
                try {
                    System.out.println(interfaces(value(i), value(j)));
                } catch (NullPointerException | IncompatibleClassChangeError e) {
                    report(e);
                }
                System.out.println("ran " + ran);
                ran = 0;
                try {
                    System.out.println(interfaceThenVirtual(value(i), value(j)));
                } catch (NullPointerException | IncompatibleClassChangeError e) {
                    report(e);
                }
                System.out.println("ran " + ran);
                ran = 0;
                try {
                    System.out.println(virtualThenInterface(value(i), value(j)));
                } catch (NullPointerException | IncompatibleClassChangeError e) {
                    report(e);
                }
                System.out.println("ran " + ran);
            }
            System.out.println("literal " + i);
            ran = 0;
            try {
                System.out.println(literalFirst(value(i)));
            } catch (NullPointerException | IncompatibleClassChangeError e) {
                report(e);
            }
            System.out.println("ran " + ran);
            ran = 0;
            try {
                System.out.println(literalSecond(value(i)));
            } catch (NullPointerException | IncompatibleClassChangeError e) {
                report(e);
            }
            System.out.println("ran " + ran);
        }
    }
}
