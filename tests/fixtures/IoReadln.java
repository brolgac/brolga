import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * What {@code IO.readln} reads, and that its stream and charset are settled by the first call.
 * {@code READLN_CHARSET}, when set, becomes {@code stdin.encoding} before that call.
 */
public class IoReadln {
    public static void main(String[] args) throws IOException {
        String charset = System.getenv("READLN_CHARSET");
        if (charset != null) {
            System.setProperty("stdin.encoding", charset);
        }
        System.out.println("read directly: " + System.in.read());
        for (String line = IO.readln(); line != null; line = IO.readln()) {
            StringBuilder hex = new StringBuilder("[");
            line.chars().forEach(c -> hex.append(Integer.toHexString(c)).append(' '));
            System.out.println(hex.append(']'));
        }
        System.out.println(IO.readln("prompt at the end> "));
        IO.println(IO.readln(null));
        System.setProperty("stdin.encoding", "ISO-8859-1");
        System.setIn(new ByteArrayInputStream("not read\n".getBytes()));
        System.out.println("after the end: " + IO.readln());
        IO.print(null);
        IO.println((Object) null);
        IO.println(3.5);
        IO.print('c');
        IO.println();
    }
}
