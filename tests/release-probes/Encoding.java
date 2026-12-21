import java.util.Locale;

public class Encoding {
    public static void main(String[] args) {
        System.out.println(Locale.getDefault() + " " + System.getProperty("user.language") + " é€");
        System.out.println(System.getProperty("stdout.encoding") + " " + java.nio.charset.Charset.defaultCharset());
    }
}
