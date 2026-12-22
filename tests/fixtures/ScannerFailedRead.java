import java.util.InputMismatchException;
import java.util.Scanner;
import java.util.function.Function;

/** Where the scanner stands after a call that rejects the next token. */
public class ScannerFailedRead {
    static void askAgain(String input) {
        Scanner in = new Scanner(input);
        while (in.hasNext()) {
            try {
                System.out.println("number " + in.nextInt());
            } catch (InputMismatchException e) {
                System.out.println("not a number: [" + in.nextLine() + "]");
            }
        }
    }

    static void rest(String label, String input, String delimiter, Function<Scanner, Object> call) {
        Scanner s = new Scanner(input);
        if (delimiter != null) {
            s.useDelimiter(delimiter);
        }
        String result;
        try {
            result = String.valueOf(call.apply(s));
        } catch (RuntimeException e) {
            result = e.getClass().getSimpleName();
        }
        String rest = s.hasNextLine() ? "[" + s.nextLine() + "]" : "none";
        System.out.println(label + " " + delimiter + " -> " + result + " rest " + rest);
    }

    public static void main(String[] args) {
        askAgain("5\nabc\n7\n");
        askAgain("  x y\n\n  12 z\n");
        for (String delimiter : new String[] {null, ",", "\\s*,\\s*", "a*"}) {
            String input = delimiter == null ? "  abc 7" : delimiter.equals("a*") ? "aabcaa7" : ",,abc,7";
            rest("nextInt", input, delimiter, Scanner::nextInt);
            rest("nextLong", input, delimiter, Scanner::nextLong);
            rest("nextByte", input, delimiter, Scanner::nextByte);
            rest("nextShort", input, delimiter, Scanner::nextShort);
            rest("nextDouble", input, delimiter, Scanner::nextDouble);
            rest("nextFloat", input, delimiter, Scanner::nextFloat);
            rest("nextBoolean", input, delimiter, Scanner::nextBoolean);
            rest("nextBigInteger", input, delimiter, Scanner::nextBigInteger);
            rest("nextBigDecimal", input, delimiter, Scanner::nextBigDecimal);
            rest("next(pattern)", input, delimiter, s -> s.next("zz"));
            rest("hasNextInt", input, delimiter, Scanner::hasNextInt);
            rest("hasNext(pattern)", input, delimiter, s -> s.hasNext("zz"));
            rest("hasNext", input, delimiter, Scanner::hasNext);
        }
        rest("out of range", "  300 x", null, Scanner::nextByte);
        rest("too long", "  99999999999999999999 x", null, Scanner::nextLong);
        rest("exponent", "  1e9999999999 x", null, Scanner::nextBigDecimal);
        rest("radix digit", "  9 x", null, s -> s.nextInt(8));
        rest("bad radix", "  abc", null, s -> s.nextInt(1));
        rest("at end", "  \n ", null, Scanner::nextInt);
        rest("twice", "  abc", null, s -> {
            try {
                s.nextInt();
            } catch (InputMismatchException e) {
                System.out.println("first failed");
            }
            return s.nextInt();
        });
        rest("then delimiter", " x,y", null, s -> {
            try {
                s.nextInt();
            } catch (InputMismatchException e) {
                System.out.println("first failed");
            }
            return s.useDelimiter(",").next();
        });
    }
}
