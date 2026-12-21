import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;

/** Members of java.lang, java.math and the atomics, called by their own type. */
public class MembersLang {
    enum Plain { ONE, TWO }

    enum WithBodies {
        ONE {
            @Override
            int value() {
                return 1;
            }
        },
        TWO {
            @Override
            int value() {
                return 2;
            }
        };

        abstract int value();
    }

    /** A sequence that is not a String. */
    record Letters(char... letters) implements CharSequence {
        @Override
        public int length() {
            return letters.length;
        }

        @Override
        public char charAt(int index) {
            return letters[index];
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new Letters(java.util.Arrays.copyOfRange(letters, start, end));
        }

        @Override
        public String toString() {
            return new String(letters);
        }
    }

    static void show(String label, Callable<?> action) {
        try {
            System.out.println(label + ": " + action.call());
        } catch (NullPointerException e) {
            System.out.println(label + ": NullPointerException");
        } catch (Exception e) {
            System.out.println(label + ": " + e);
        }
    }

    static void sequences() {
        CharSequence[] all = {"sequence", new StringBuilder("sequence"), new StringBuffer("sequence"),
            new Letters("sequence".toCharArray())};
        for (CharSequence each : all) {
            String name = each.getClass().getSimpleName();
            System.out.println(name + " " + each.subSequence(2, 5) + " [" + each.subSequence(8, 8) + "] "
                    + each.subSequence(0, 8).length());
            if (!(each instanceof Letters)) {
                show(name + " past the end", () -> each.subSequence(2, 9));
                show(name + " backwards", () -> each.subSequence(5, 2));
                show(name + " from below", () -> each.subSequence(-1, 2));
            }
        }
        CharSequence builder = new StringBuilder("changing");
        CharSequence part = builder.subSequence(0, 6);
        ((StringBuilder) builder).setCharAt(0, 'X');
        System.out.println(part + " " + builder);
    }

    static void codePoints() {
        char[] mixed = {'a', 0xD83D, 0xDE00, 0xDE00, 0xD83D, 'b', 0xD83D};
        for (CharSequence text : new CharSequence[] {new String(mixed), new StringBuilder().append(mixed), new Letters(mixed)}) {
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < mixed.length; i++) {
                line.append(Integer.toHexString(Character.codePointAt(text, i))).append(' ');
            }
            System.out.println(line.toString().trim());
        }
        show("codePointAt past the end", () -> Character.codePointAt("ab", 2));
        show("codePointAt from below", () -> Character.codePointAt("ab", -1));
        show("codePointAt of a builder", () -> Character.codePointAt(new StringBuilder("ab"), 2));
    }

    static void enums() {
        System.out.println(Plain.ONE.equals(Plain.ONE) + " " + Plain.ONE.equals(Plain.TWO) + " " + Plain.ONE.equals(null)
                + " " + Plain.ONE.equals("ONE") + " " + Plain.ONE.equals(WithBodies.ONE));
        System.out.println(WithBodies.ONE.equals(WithBodies.valueOf("ONE")) + " " + WithBodies.TWO.equals(WithBodies.ONE));
        Enum<?> any = Plain.TWO;
        System.out.println(any.equals(Plain.TWO) + " " + any.equals(WithBodies.TWO));
    }

    static void boxes() {
        for (Float each : new Float[] {0f, -0f, 1.5f, Float.NaN, Float.MIN_VALUE, Float.NEGATIVE_INFINITY}) {
            System.out.println(each.floatValue() + " " + Integer.toHexString(Float.floatToIntBits(each.floatValue())));
        }
        Float none = null;
        show("floatValue of null", () -> none.floatValue());
        Boolean yes = Boolean.valueOf("TRUE");
        Boolean no = Boolean.valueOf("yes");
        System.out.println(yes.toString() + " " + no.toString() + " " + (yes.toString() == "true"));
        AtomicBoolean flag = new AtomicBoolean(true);
        AtomicBoolean other = new AtomicBoolean(false);
        System.out.println(flag.get() + " " + other.get() + " " + flag + " " + flag.compareAndSet(true, false) + " " + flag
                + " " + other.getAndSet(true) + " " + other);
    }

    static void strictMath() {
        int[] ints = {0, 1, -1, Integer.MAX_VALUE, Integer.MIN_VALUE};
        for (int a : ints) {
            StringBuilder line = new StringBuilder();
            for (int b : ints) {
                line.append(StrictMath.max(a, b)).append('/').append(StrictMath.min(a, b)).append(' ');
            }
            System.out.println(line.toString().trim());
        }
        double[] doubles = {0.0, -0.0, 1.5, Double.NaN, Double.MIN_VALUE, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (double a : doubles) {
            StringBuilder line = new StringBuilder();
            for (double b : doubles) {
                line.append(StrictMath.max(a, b)).append('/').append(StrictMath.min(a, b)).append(' ');
            }
            System.out.println(line.toString().trim());
        }
    }

    static void decimals() {
        for (String text : new String[] {"0", "-1", "9223372036854775807", "-9223372036854775808", "123456789012345678901234567890"}) {
            BigDecimal decimal = new BigDecimal(new BigInteger(text));
            System.out.println(decimal + " " + decimal.scale() + " " + decimal.precision() + " " + decimal.hashCode());
        }
        show("a decimal of null", () -> new BigDecimal((BigInteger) null));
        for (String text : new String[] {"1.1", "-1.1", "1.0", "-0.5", "2.5", "0"}) {
            BigDecimal decimal = new BigDecimal(text);
            System.out.println(text + " " + decimal.setScale(0, RoundingMode.CEILING) + " "
                    + decimal.divide(new BigDecimal(3), 2, RoundingMode.CEILING));
        }
        System.out.println(RoundingMode.CEILING + " " + RoundingMode.CEILING.ordinal() + " " + RoundingMode.valueOf(2));
    }

    static void callables() throws Exception {
        Callable<String> value = () -> "called";
        Callable<Object> failing = () -> {
            throw new java.io.IOException("checked");
        };
        System.out.println(value.call());
        show("call", failing);
    }

    public static void main(String[] args) throws Exception {
        sequences();
        codePoints();
        enums();
        boxes();
        strictMath();
        decimals();
        callables();
    }
}
