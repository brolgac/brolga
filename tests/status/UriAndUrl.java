import java.net.URI;

/** Missing: {@code java.net.URI}, {@code URL} and networking. */
public class UriAndUrl {
    public static void main(String[] args) {
        System.out.println(URI.create("https://example.com").getHost());
    }
}
