import java.util.Locale;
import java.util.Scanner;

/** Radixes, the big number methods, and the number forms a locale without data leaves alone. */
public class ScannerRadix {
    interface Op {
        Object run(Scanner s);
    }

    static String run(Scanner s, Op op) {
        try {
            Object o = op.run(s);
            return o instanceof Scanner ? "scanner" : String.valueOf(o);
        } catch (Exception e) {
            return e.getClass().getName() + ": " + e.getMessage();
        }
    }

    static void probe(String label, String input, Op op) {
        Scanner s = new Scanner(input);
        String result = run(s, op);
        String rest = run(s, t -> t.hasNext() ? t.next() : "<none>");
        System.out.println(label + " \"" + input + "\" -> " + result + " | rest " + rest + " | radix " + s.radix());
    }

    public static void main(String[] args) {
        System.out.println("locale " + Locale.getDefault(Locale.Category.FORMAT));
        for (int r : new int[] {Integer.MIN_VALUE, -1, 0, 1, 2, 36, 37, 100}) {
            probe("useRadix " + r, "1", s -> s.useRadix(r).nextInt());
            probe("nextInt(" + r + ")", "1", s -> s.nextInt(r));
            probe("hasNextInt(" + r + ")", "1", s -> s.hasNextInt(r));
            probe("nextInt(" + r + ") empty", "", s -> s.nextInt(r));
            probe("hasNextInt(" + r + ") empty", "", s -> s.hasNextInt(r));
            probe("nextInt(" + r + ") word", "!", s -> s.nextInt(r));
            probe("hasNextByte(" + r + ")", "1", s -> s.hasNextByte(r));
            probe("nextByte(" + r + ")", "1", s -> s.nextByte(r));
            probe("hasNextShort(" + r + ")", "1", s -> s.hasNextShort(r));
            probe("nextShort(" + r + ")", "1", s -> s.nextShort(r));
            probe("hasNextLong(" + r + ")", "1", s -> s.hasNextLong(r));
            probe("nextLong(" + r + ")", "1", s -> s.nextLong(r));
            probe("hasNextBigInteger(" + r + ")", "1", s -> s.hasNextBigInteger(r));
            probe("nextBigInteger(" + r + ")", "1", s -> s.nextBigInteger(r));
        }
        String[] inputs = {
            "1", "-1", "+1", "ff", "FF", "-fF", "7fffffff", "80000000", "-80000000", "0x1F", "0", "00ff", "101",
            "102", "z", "Z", "zz", "1,000", "f,000", "0,000", "ff,fff", "1,ff", "1,0000", "١٢", "１２", "Ａ",
            "1.5", "a.8", "1e5", "e", "NaN", "Infinity", "--1", "+-1", "-", "", "true",
            "ffffffffffffffffffff", "7f", "80", "7fff", "8000", "1_000", "#10", "\u2212"
        };
        for (int r : new int[] {2, 8, 16, 36}) {
            for (String in : inputs) {
                probe("has " + r, in, s -> s.hasNextInt(r) + " " + s.hasNextByte(r) + " " + s.hasNextShort(r) + " "
                        + s.hasNextLong(r) + " " + s.hasNextBigInteger(r));
                probe("int " + r, in, s -> s.nextInt(r));
                probe("byte " + r, in, s -> s.nextByte(r));
                probe("short " + r, in, s -> s.nextShort(r));
                probe("long " + r, in, s -> s.nextLong(r));
                probe("big " + r, in, s -> s.nextBigInteger(r));
            }
        }
        for (String in : inputs) {
            probe("useRadix16 has", in, s -> {
                s.useRadix(16);
                return s.hasNextInt() + " " + s.hasNextFloat() + " " + s.hasNextDouble() + " "
                        + s.hasNextBigDecimal() + " " + s.hasNextBigInteger() + " " + s.hasNextBoolean();
            });
            probe("useRadix16 double", in, s -> s.useRadix(16).nextDouble());
            probe("useRadix16 float", in, s -> s.useRadix(16).nextFloat());
            probe("useRadix16 bigdec", in, s -> s.useRadix(16).nextBigDecimal());
            probe("useRadix2 double", in, s -> s.useRadix(2).nextDouble());
        }
        probe("explicit after use", "11", s -> s.useRadix(2).nextInt(16));
        probe("use after explicit", "11 11", s -> s.nextInt(16) + " " + s.nextInt() + " " + s.radix());
        probe("has then next other", "11", s -> s.hasNextInt(16) + " " + s.nextInt(2));
        probe("reset", "11 11", s -> s.useRadix(2).nextInt() + " " + s.reset().nextInt() + " " + s.radix());

        String[] bigs = {
            "1", "-1", "+1", "1.5", "-1,234.5", "1,000", "1,00", ".5", "5.", "1e3", "1E-3", "-1.50e+2", "NaN",
            "Infinity", "-Infinity", "∞", "-∞", "1e", "e5", "0x10", "0x1p3", "0x1.8p1", "١.٢", "１", "007.500",
            "1e999999999", "1e9999999999", "123456789012345678901234567890.12345", "1,234e-2", "1.5f", "abc", "",
            "-0.0", "1,234,567", "0,123"
        };
        for (String in : bigs) {
            probe("hasNextBigDecimal", in, Scanner::hasNextBigDecimal);
            probe("nextBigDecimal", in, Scanner::nextBigDecimal);
            probe("hasNextBigInteger", in, Scanner::hasNextBigInteger);
            probe("nextBigInteger", in, Scanner::nextBigInteger);
            probe("nextDouble", in, Scanner::nextDouble);
        }
    }
}
