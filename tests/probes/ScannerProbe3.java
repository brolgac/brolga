import java.io.InputStream;
import java.io.Reader;
import java.util.Scanner;
import java.util.regex.Pattern;

/** Null arguments, Iterator.remove, and System.in after a Scanner closes it. */
public class ScannerProbe3 {
    static void p(String label, Runnable r) {
        try {
            r.run();
            System.out.println(label + " -> ok");
        } catch (Exception e) {
            System.out.println(label + " -> " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] a) throws Exception {
        p("new Scanner((String) null)", () -> new Scanner((String) null));
        p("new Scanner((InputStream) null)", () -> new Scanner((InputStream) null));
        p("new Scanner((Readable) null)", () -> new Scanner((Readable) null));
        p("new Scanner(in, (String) null)", () -> new Scanner(System.in, (String) null));
        p("new Scanner(in, \"nope\")", () -> new Scanner(System.in, "nope"));
        p("useDelimiter((String) null)", () -> new Scanner("a").useDelimiter((String) null));
        p("useDelimiter((Pattern) null)", () -> new Scanner("a").useDelimiter((Pattern) null).hasNext());
        p("hasNext((String) null)", () -> new Scanner("a").hasNext((String) null));
        p("next((Pattern) null)", () -> new Scanner("a").next((Pattern) null));
        p("remove", () -> new Scanner("a").remove());
        Scanner s = new Scanner(System.in);
        System.out.println("first line: " + s.nextLine());
        s.close();
        p("System.in.read after close", () -> {
            try {
                System.out.println("read " + System.in.read());
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
        p("new Scanner(System.in).nextLine after close", () -> new Scanner(System.in).nextLine());
        p("new Scanner(System.in).hasNextLine after close", () -> System.out.println(new Scanner(System.in).hasNextLine()));
        Scanner t = new Scanner(new java.io.StringReader("x\ny"));
        t.close();
        p("ioException after reader close", () -> System.out.println(t.ioException()));
    }
}
