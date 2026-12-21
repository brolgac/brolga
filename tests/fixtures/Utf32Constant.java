import java.nio.charset.StandardCharsets;

/** Reads one UTF-32 constant and looks no charset up by name. */
public class Utf32Constant {
    public static void main(String[] args) {
        byte[] encoded = "héllo 😀".getBytes(StandardCharsets.UTF_32LE);
        System.out.println(encoded.length + " " + new String(encoded, StandardCharsets.UTF_32LE).length());
    }
}
