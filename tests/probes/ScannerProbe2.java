import java.util.Scanner;

/** Follow-up cases: overflow messages through grouping and Unicode digits, signs, negative zero. */
public class ScannerProbe2 {
    static void p(String label, String in, java.util.function.Function<Scanner, Object> op) {
        Scanner s = new Scanner(in);
        String r;
        try {
            r = String.valueOf(op.apply(s));
        } catch (Exception e) {
            r = e.getClass().getName() + ": " + e.getMessage();
        }
        System.out.println(label + " [" + in + "] -> " + r);
    }

    public static void main(String[] a) {
        p("nextInt", "3,000,000,000", Scanner::nextInt);
        p("nextInt", "+2147483648", Scanner::nextInt);
        p("nextInt", "١١١١١١١١١١١", Scanner::nextInt);
        p("nextInt", "−5", Scanner::nextInt);
        p("nextInt", "1,000.5", Scanner::nextInt);
        p("nextShort", "40,000", Scanner::nextShort);
        p("nextShort", "-40000", Scanner::nextShort);
        p("nextLong", "+9,223,372,036,854,775,808", Scanner::nextLong);
        p("nextFloat", "1e40", Scanner::nextFloat);
        p("nextFloat", "1,5", Scanner::nextFloat);
        p("nextDouble", "-0", Scanner::nextDouble);
        p("nextDouble", "-0.0", Scanner::nextDouble);
        p("nextDouble", "1,000,000", Scanner::nextDouble);
        p("nextDouble", "1.5E3", Scanner::nextDouble);
        p("nextDouble", "1e+", Scanner::nextDouble);
        p("nextDouble", "1e٢", Scanner::nextDouble);
        p("nextDouble", "１．５", Scanner::nextDouble);
        p("nextDouble", ".", Scanner::nextDouble);
        p("nextDouble", "+.e1", Scanner::nextDouble);
        p("nextDouble", "1e2.5", Scanner::nextDouble);
        p("nextDouble", "0.1", Scanner::nextDouble);
        p("nextDouble", "0001,000", Scanner::nextDouble);
        p("nextInt", "0001,000", Scanner::nextInt);
        p("nextInt", "01,000", Scanner::nextInt);
        p("nextInt", "0,000", Scanner::nextInt);
        p("nextDouble", "1,000,00.5", Scanner::nextDouble);
        p("nextDouble", ",5", Scanner::nextDouble);
        p("nextDouble", "NaN1", Scanner::nextDouble);
        p("nextBigInt?", "x", s -> s.hasNext("x"));
        p("nextLine twice", "a\n", s -> s.nextLine() + "|" + s.hasNextLine());
        p("hasNextLine empty after nl", "a\n\n", s -> s.nextLine() + "|" + s.hasNextLine() + "|[" + s.nextLine() + "]|" + s.hasNextLine());
        p("delim ;then int", "4;5", s -> s.useDelimiter(";").nextInt() + s.nextInt());
        p("findInLine", "ab12", s -> s.findInLine("\\d+"));
    }
}
