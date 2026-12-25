import java.net.URI;

/** Missing: opening a connection through {@code URL}, and {@code IDN}. */
public class UriAndUrl {
    public static void main(String[] args) throws Exception {
        System.out.println(URI.create("https://example.com").toURL().openStream());
    }
}
