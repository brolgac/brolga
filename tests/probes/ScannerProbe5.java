import java.util.NoSuchElementException;
import java.util.Scanner;

/** Whether next(), nextInt() or next(pattern) failing at end of input consumes the trailing delimiters. */
public class ScannerProbe5 {
    static String after(Scanner s, String what, Runnable r) {
        try {
            r.run();
            return what + " ok";
        } catch (NoSuchElementException e) {
            return what + " " + e.getClass().getSimpleName() + ", then hasNextLine " + s.hasNextLine();
        }
    }

    public static void main(String[] a) {
        String src = a.length > 0 ? null : "x  \n  ";
        Scanner s1 = src == null ? new Scanner(System.in) : new Scanner(src);
        s1.next();
        System.out.println(after(s1, "next", s1::next));
        if (src != null) {
            Scanner s2 = new Scanner(src);
            s2.next();
            System.out.println(after(s2, "nextInt", s2::nextInt));
            Scanner s3 = new Scanner(src);
            s3.next();
            System.out.println(after(s3, "next(pattern)", () -> s3.next("q")));
            Scanner s4 = new Scanner(src);
            s4.next();
            System.out.println(after(s4, "nextLine twice", () -> { s4.nextLine(); s4.nextLine(); s4.nextLine(); }));
            Scanner s5 = new Scanner("x  y");
            System.out.println("mismatch mid: " + after(s5, "nextInt", s5::nextInt) + " next=" + s5.next());
        }
    }
}
