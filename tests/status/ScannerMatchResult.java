import java.util.Scanner;

// The groups of the match after a number, and its positions in a long input.
public class ScannerMatchResult {
    public static void main(String[] args) {
        Scanner s = new Scanner("7 ".repeat(2000));
        s.nextInt();
        System.out.println(s.match().groupCount());
        for (int i = 1; i < 2000; i++) {
            s.nextInt();
        }
        System.out.println(s.match().start());
    }
}
