import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/** System.out and System.err: buffering, ordering on one pipe, print forms, and replacement. */
public class IoStandardStreams {
    static class Loud {
        @Override
        public String toString() {
            throw new IllegalStateException("no text");
        }
    }

    public static void main(String[] args) throws IOException {
        System.out.println("start");
        System.err.println("err line");
        System.out.print("no newline, ");
        System.err.print("err no newline, ");
        System.out.println("then newline");

        // write(int) bytes wait in a 128-byte buffer until a newline, a print or a flush.
        System.out.write('a');
        System.out.write('b');
        System.err.println("between");
        System.out.write('\n');
        System.out.write('c');
        System.out.print("");
        System.out.print(new char[0]);
        System.err.println("after empty prints");
        System.out.print("d");
        System.out.println();
        for (int i = 0; i < 300; i++) {
            System.out.write('0' + i % 10);
        }
        System.err.println("after 300 bytes");
        System.out.flush();
        System.out.println();

        System.out.println(new char[] { 'c', 'h', 'a', 'r', 's' });
        System.out.print(new char[] { 'x', 'y' });
        System.out.println();
        System.out.println((String) null);
        System.out.println((Object) null);
        System.out.print((String) null);
        System.out.print((Object) null);
        System.out.println();
        try {
            System.out.print((char[]) null);
        } catch (NullPointerException e) {
            System.out.println("print(char[] null) throws");
        }
        try {
            System.out.println((char[]) null);
        } catch (NullPointerException e) {
            System.out.println("println(char[] null) throws");
        }
        try {
            System.out.println(new Loud());
        } catch (IllegalStateException e) {
            System.out.println("toString threw: " + e.getMessage());
        }
        System.out.println(true);
        System.out.println('q');
        System.out.println(12);
        System.out.println(-34L);
        System.out.println(1.5f);
        System.out.println(2.25);
        System.out.print(false);
        System.out.print('r');
        System.out.print(7);
        System.out.print(8L);
        System.out.print(0.5f);
        System.out.print(0.25);
        System.out.println();
        System.out.append("appended").append('!').append("xyz", 1, 2).append(null).append(null, 0, 2);
        System.out.println();
        System.out.write(new byte[] { 'b', 'y', 't', 'e', 's', '\n' });
        System.out.write(new byte[] { 'o', 'f', 'f', '\n' }, 1, 3);
        System.out.writeBytes(new byte[] { 'w', 'b', '\n' });
        System.out.println("checkError " + System.out.checkError() + " " + System.err.checkError());
        System.out.println("line separator " + System.lineSeparator().equals("\n"));

        // Non-ASCII text goes out in the locale's charset: '?' for each character under C.
        System.out.println("charset " + System.out.charset() + " " + System.err.charset());
        System.out.println("café € 😀 \ud800 end");
        System.out.print('\ud83d');
        System.out.print('\ude00');
        System.out.println();
        System.out.print('\ud83d');
        System.out.println("x");

        // A long print reaches the descriptor in 8192-byte pieces.
        System.out.println("y".repeat(20000));

        // setOut and setErr replace the fields; the uncaught handler and later prints use them.
        PrintStream original = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
        System.out.println("captured line");
        System.out.print(42);
        System.setOut(original);
        System.out.println("captured: [" + captured.toString(StandardCharsets.UTF_8) + "]");
        PrintStream originalErr = System.err;
        System.setErr(System.out);
        System.err.println("err now goes to out");
        System.setErr(originalErr);
        System.err.println("err restored");

        OutputStream counting = new OutputStream() {
            int count;

            @Override
            public void write(int b) {
                count++;
            }

            @Override
            public String toString() {
                return "counted " + count;
            }
        };
        System.setOut(new PrintStream(counting));
        System.out.println("12345");
        System.setOut(original);
        System.out.println(counting);

        // Bytes written with write(int) and never flushed are lost at exit.
        System.out.write('L');
        System.err.write('E');
    }
}
