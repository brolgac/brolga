import java.util.Scanner;

/**
 * Token loops reach end of input with delimiters that can match the empty string. Each loop
 * stops after a fixed count, so a scanner that keeps returning tokens prints that instead of
 * growing without bound.
 */
public class ScannerEndOfInput {
    private static final int LIMIT = 1000;

    static void tokens(String delimiter, String input) {
        Scanner s = new Scanner(input).useDelimiter(delimiter);
        StringBuilder b = new StringBuilder();
        int n = 0;
        while (s.hasNext()) {
            if (++n > LIMIT) {
                b.append(" ... no end after ").append(LIMIT).append(" tokens");
                break;
            }
            b.append('[').append(s.next()).append(']');
        }
        System.out.println(delimiter + " on \"" + input + "\": " + b);
    }

    public static void main(String[] args) {
        String[] delimiters = {"x*", "", "\\s*", ",*", "(?=,)", "\\b", "a?", ",|"};
        String[] inputs = {"abc", "", "a,b,", " a b ", ",,", "xax"};
        for (String d : delimiters) {
            for (String in : inputs) {
                tokens(d, in);
            }
        }
    }
}
