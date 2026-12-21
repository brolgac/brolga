import java.util.function.Function;
import java.util.function.Supplier;

/** Lambdas that box byte, short and char results and unbox such arguments, as LambdaMetafactory does. */
public class LambdaNarrowBoxing {
    static byte b() {
        return (byte) -7;
    }

    static short s() {
        return (short) 30000;
    }

    static char c() {
        return 'q';
    }

    static String showByte(byte v) {
        return "byte " + v;
    }

    static String showShort(short v) {
        return "short " + v;
    }

    static String showChar(char v) {
        return "char " + v;
    }

    static void print(Object o) {
        System.out.println(o + " " + o.getClass().getName());
    }

    public static void main(String[] args) {
        Supplier<Object> sb = LambdaNarrowBoxing::b;
        Supplier<Object> ss = LambdaNarrowBoxing::s;
        Supplier<Object> sc = LambdaNarrowBoxing::c;
        Supplier<Byte> tb = LambdaNarrowBoxing::b;
        Supplier<Character> tc = LambdaNarrowBoxing::c;
        print(sb.get());
        print(ss.get());
        print(sc.get());
        print(tb.get());
        print(tc.get());
        Function<Byte, String> fb = LambdaNarrowBoxing::showByte;
        Function<Short, String> fs = LambdaNarrowBoxing::showShort;
        Function<Character, String> fc = LambdaNarrowBoxing::showChar;
        System.out.println(fb.apply((byte) 5) + ", " + fs.apply((short) -2) + ", " + fc.apply('z'));
        try {
            System.out.println(fb.apply(null));
        } catch (NullPointerException e) {
            System.out.println("NullPointerException");
        }
    }
}
