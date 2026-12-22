import java.util.Scanner;

/** Big numbers from a Scanner that is given no pattern. */
public class ScannerBigNumbers {
    public static void main(String[] args) {
        Scanner s = new Scanner("123456789012345678901234567890 -ff 42 word");
        System.out.println(s.hasNextBigInteger());
        System.out.println(s.nextBigInteger());
        System.out.println(s.nextBigInteger(16));
        System.out.println(s.hasNextBigDecimal());
        System.out.println(s.nextBigDecimal());
        System.out.println(s.hasNextBigInteger());
    }
}
