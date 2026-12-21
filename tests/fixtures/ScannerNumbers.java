import java.util.Scanner;
import java.util.function.Function;

/**
 * Scanner's number forms under a US English default locale: signs, group commas, digits of other
 * scripts, decimals, exponents, NaN and Infinity, overflow, and what is left after a mismatch.
 */
public class ScannerNumbers {
    static void probe(String label, String input, Function<Scanner, Object> op) {
        Scanner s = new Scanner(input);
        StringBuilder out = new StringBuilder(label).append(" [").append(escape(input)).append("] -> ");
        try {
            out.append(op.apply(s));
        } catch (RuntimeException e) {
            out.append(e.getClass().getName()).append(": ").append(e.getMessage());
        }
        out.append(" | left ").append(s.hasNext() ? escape(s.next()) : "<none>");
        System.out.println(out);
    }

    static String escape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x20 && c < 0x7f) {
                b.append(c);
            } else {
                b.append("\\u").append(Integer.toHexString(c | 0x10000).substring(1));
            }
        }
        return b.toString();
    }

    public static void main(String[] args) {
        String[] integers = {"5", "+5", "-5", "-0", "007", "1,000", "-1,000", "+1,000", "1,00", "1,0000",
            ",100", "100,", "10,00,000", "1,000,000", "12,345,678", "1000,000", "0,000", "01,000", "0001,000",
            "\u0661\u0662", "\uff15", "\u0661,\u0662\u0663\u0664", "2147483647", "2147483648", "-2147483648",
            "-2147483649", "+2147483648", "3,000,000,000",
            "\u0661\u0661\u0661\u0661\u0661\u0661\u0661\u0661\u0661\u0661\u0661", "0x10", "1_000", "abc", "5abc",
            "--5", "+-5", "+", "-", "(5)", "\u22125", "1,000.5", "1e3"};
        for (String in : integers) {
            probe("nextInt", in, Scanner::nextInt);
            probe("hasNextInt", in, Scanner::hasNextInt);
        }
        String[] longs = {"9223372036854775807", "9223372036854775808", "-9223372036854775808",
            "1,000,000,000,000", "+9,223,372,036,854,775,808", "2147483648"};
        for (String in : longs) {
            probe("nextLong", in, Scanner::nextLong);
            probe("hasNextLong", in, Scanner::hasNextLong);
        }
        String[] smalls = {"127", "128", "-128", "-129", "32767", "40000", "40,000", "-40000", "1,2"};
        for (String in : smalls) {
            probe("nextByte", in, Scanner::nextByte);
            probe("hasNextByte", in, Scanner::hasNextByte);
            probe("nextShort", in, Scanner::nextShort);
            probe("hasNextShort", in, Scanner::hasNextShort);
        }
        String[] decimals = {"1.5", "-1.5", "+1.5", "1,234.5", "1,234,567.25", ".5", "-.5", "5.", "1.", "1e3",
            "1E-3", "1.5e+2", "1.5E3", "1,000e2", "e3", "1e", "1e+", "1e2.5", "NaN", "-NaN", "+NaN", "Infinity",
            "-Infinity", "+Infinity", "infinity", "nan", "NaN1", "0x1p3", "1.5f", "1d", "1.5.5", "1,2.5",
            "1,000,00.5", ",5", ".", "+.e1", "\u0661.\u0662", "1e\u0662", "\uff11\uff0e\uff15", "007.5",
            "0001,000", "-", "4", "-0", "-0.0", "0.1", "1,000,000", "123456789012345678901234567890", "1e400",
            "4.9e-324", "1e-400", "\u221e", "-\u221e", "+\u221e", "\u221e1", "1\u221e"};
        for (String in : decimals) {
            probe("nextDouble", in, Scanner::nextDouble);
            probe("hasNextDouble", in, Scanner::hasNextDouble);
        }
        String[] floats = {"1.1", "1e40", "-1e-50", "3.4028235e38", "1,5", "16777217", "-\u221e"};
        for (String in : floats) {
            probe("nextFloat", in, Scanner::nextFloat);
            probe("hasNextFloat", in, Scanner::hasNextFloat);
        }
        String[] booleans = {"true", "TRUE", "False", "fAlSe", "yes", "1", "truex"};
        for (String in : booleans) {
            probe("nextBoolean", in, Scanner::nextBoolean);
            probe("hasNextBoolean", in, Scanner::hasNextBoolean);
        }
        probe("mismatch then next", "abc 4", s -> {
            try {
                return s.nextInt();
            } catch (RuntimeException e) {
                return e.getClass().getSimpleName() + " then " + s.next() + " " + s.nextInt();
            }
        });
        probe("hasNextInt is no read", "x 1", s -> s.hasNextInt() + " " + s.hasNextInt() + " " + s.hasNext());
        probe("sum", " 1 2,000 -3\n4.5 ", s -> {
            double sum = 0;
            while (s.hasNextDouble()) {
                sum += s.nextDouble();
            }
            return sum;
        });
    }
}
