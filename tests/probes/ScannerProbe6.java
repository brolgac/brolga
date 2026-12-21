import java.util.Scanner;

/** Which calls block on an interactive source when a non-matching token ends the buffered input. */
public class ScannerProbe6 {
    public static void main(String[] a) {
        Scanner in = new Scanner(System.in);
        String mode = a[0];
        System.out.print("P1> ");
        System.out.println(mode.equals("line") ? in.nextLine() : String.valueOf(in.hasNextInt()));
        System.out.print("P2> ");
        System.out.println(in.hasNextInt());
        System.out.print("P3> ");
        System.out.println(in.hasNext());
        System.out.print("P4> ");
        System.out.println(in.next());
    }
}
