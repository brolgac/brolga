// A charset outside the standard ones.
import java.nio.charset.Charset;

public class Charsets {
    public static void main(String[] args) {
        try {
            System.out.println(Charset.forName("windows-1252").name());
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}
