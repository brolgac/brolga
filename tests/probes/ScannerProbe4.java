import java.util.Scanner;

/** What a failed hasNext at end of input consumes, seen through hasNextLine and nextLine. */
public class ScannerProbe4 {
    static void p(String label, String in, java.util.function.Function<Scanner, Object> op) {
        Scanner s = new Scanner(in);
        String r;
        try {
            r = String.valueOf(op.apply(s));
        } catch (Exception e) {
            r = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        System.out.println(label + " [" + in.replace("\n", "\\n") + "] -> " + r);
    }

    public static void main(String[] a) {
        p("next,hasNext,hasNextLine", "a\n", s -> s.next() + " " + s.hasNext() + " " + s.hasNextLine());
        p("next,hasNextLine", "a\n", s -> s.next() + " " + s.hasNextLine());
        p("next,hasNext,nextLine", "a  \n  ", s -> s.next() + " " + s.hasNext() + " [" + s.nextLine() + "]");
        p("hasNext,hasNextLine", "  \n ", s -> s.hasNext() + " " + s.hasNextLine());
        p("hasNextLine first", "  \n ", s -> s.hasNextLine() + " [" + s.nextLine() + "] " + s.hasNextLine());
        p("hasNextInt false mid", "a  \nb", s -> s.hasNextInt() + " [" + s.nextLine() + "]");
        p("next then hasNextInt at end", "1 \n", s -> s.next() + " " + s.hasNextInt() + " " + s.hasNextLine());
        p("delim , end", "a,,", s -> s.useDelimiter(",").next() + " " + s.hasNext() + " " + s.hasNextLine());
        p("delim , end2", "a,,\n", s -> s.useDelimiter(",").next() + " " + s.hasNext() + " " + s.hasNextLine() + " [" + s.nextLine() + "]");
        p("delim ;", "a;x", s -> s.useDelimiter(";").next() + " " + s.hasNext() + " [" + s.nextLine() + "]");
        p("next(pat) fail at end", "a \n", s -> s.next() + " " + s.hasNext("z") + " " + s.hasNextLine());
        p("hasNext twice", "a\n", s -> s.next() + " " + s.hasNext() + " " + s.hasNext() + " " + s.hasNextLine());
    }
}
