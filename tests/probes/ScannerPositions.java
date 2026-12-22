import java.util.Scanner;

/**
 * Finds the first token whose {@code match().start()} is not its index in the input. On OpenJDK the
 * positions start over once the scanner drops input from its buffer of 1,024 characters.
 */
public class ScannerPositions {
    static void find(int length) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; b.length() < 20000; i++) {
            b.append("a".repeat(length)).append(i).append(' ');
        }
        String input = b.toString();
        Scanner s = new Scanner(input);
        int at = 0;
        for (int n = 0; s.hasNext(); n++) {
            String token = s.next();
            int expected = input.indexOf(token, at);
            at = expected + token.length();
            if (s.match().start() != expected) {
                System.out.println("length " + length + ": token " + n + " at " + expected + " reports " + s.match().start());
                return;
            }
        }
        System.out.println("length " + length + ": no difference");
    }

    public static void main(String[] args) {
        for (int length : new int[] {2, 7, 60, 700, 1500}) {
            find(length);
        }
    }
}
