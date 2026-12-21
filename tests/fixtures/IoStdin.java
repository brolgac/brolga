import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** System.in, fed from a file: bytes, counts, marks, a reader on top, and end of input. */
public class IoStdin {
    public static void main(String[] args) throws IOException {
        InputStream in = System.in;
        System.out.println(in.getClass().getName() + " markSupported=" + in.markSupported());
        System.out.println("available " + in.available());
        System.out.println("read " + in.read() + " " + in.read());
        byte[] buf = new byte[5];
        System.out.println("read(buf) " + in.read(buf) + " " + new String(buf, StandardCharsets.US_ASCII));
        System.out.println("read(buf,0,0) " + in.read(buf, 0, 0));
        in.mark(100);
        System.out.println("after mark " + (char) in.read() + (char) in.read());
        in.reset();
        System.out.println("after reset " + (char) in.read());
        System.out.println("skip " + in.skip(2));
        System.out.println("available " + in.available());

        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        int n = 0;
        while ((line = reader.readLine()) != null) {
            StringBuilder codes = new StringBuilder();
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                codes.append(c < 0x80 ? String.valueOf(c) : "\\u" + Integer.toHexString(c));
            }
            System.out.println("line " + n++ + ": " + codes);
        }
        System.out.println("end " + in.read() + " " + in.read(buf) + " " + in.read(buf, 0, 0) + " " + in.available());
        in.close();
        try {
            in.read();
        } catch (IOException e) {
            System.out.println(e);
        }
        try {
            in.available();
        } catch (IOException e) {
            System.out.println(e);
        }
    }
}
