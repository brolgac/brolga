import java.security.KeyStore;

/** Missing: {@code KeyStore}, {@code Key} and their exceptions. */
public class KeyStores {
    public static void main(String[] args) throws Exception {
        System.out.println(KeyStore.getInstance("PKCS12").getType());
    }
}
