import java.util.Scanner;

/**
 * Calls the search methods on lines typed one at a time. A call that waits for more than the JVM
 * does never prints the next prompt.
 */
public class ScannerWaits {
    static Scanner in = new Scanner(System.in);

    static void show(Object value) {
        System.out.println("  got " + value);
    }

    static void rest() {
        System.out.println("  rest '" + in.nextLine() + "'");
    }

    public static void main(String[] args) {
        System.out.print("in line: ");
        show(in.findInLine("[A-Z]\\w+"));
        rest();
        System.out.print("in line, absent: ");
        show(in.findInLine("x"));
        rest();
        System.out.print("in line, empty match: ");
        show(in.findInLine("x*"));
        rest();
        System.out.print("horizon reached: ");
        show(in.findWithinHorizon("\\d+", 4));
        rest();
        System.out.print("horizon not needed: ");
        show(in.findWithinHorizon("\\d+", 100));
        rest();
        System.out.print("lookahead past the horizon: ");
        show(in.findWithinHorizon("a(?!bc)", 1));
        rest();
        System.out.print("skip: ");
        in.skip(">+");
        show(in.match().group());
        rest();
        System.out.print("find all: ");
        show(in.findAll("\\w=\\w").findFirst().map(m -> m.group()));
        rest();
        System.out.print("tokens: ");
        show(in.tokens().findFirst());
        rest();
        System.out.print("pattern: ");
        show(in.hasNext("[a-z]+"));
        show(in.next("[a-z]+"));
        rest();
        System.out.print("big integer: ");
        show(in.nextBigInteger());
        rest();
        System.out.print("big decimal: ");
        show(in.nextBigDecimal());
        rest();
        // A failed skip reads to the end of the input, as on the JVM.
        System.out.print("failed skip: ");
        try {
            in.skip("z");
        } catch (RuntimeException e) {
            show(e.getClass().getSimpleName());
        }
        rest();
        show(in.findInLine("a"));
        show(in.findWithinHorizon("a", 0));
    }
}
