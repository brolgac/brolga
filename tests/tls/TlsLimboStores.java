import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;

/** For each folder argument, writes trust.p12 with the certificates of its root-N.pem files. */
public class TlsLimboStores {
    public static void main(String[] args) throws IOException, GeneralSecurityException {
        var certificates = CertificateFactory.getInstance("X.509");
        for (var folder : args) {
            var store = KeyStore.getInstance("PKCS12");
            store.load(null, null);
            for (int n = 0; Files.exists(Path.of(folder, "root-" + n + ".pem")); n++) {
                var pem = Files.readAllBytes(Path.of(folder, "root-" + n + ".pem"));
                try {
                    store.setCertificateEntry("root-" + n,
                            certificates.generateCertificate(new ByteArrayInputStream(pem)));
                } catch (GeneralSecurityException unreadable) {
                    System.out.println(folder + "\t" + n + "\t" + unreadable.getMessage());
                }
            }
            try (OutputStream out = Files.newOutputStream(Path.of(folder, "trust.p12"))) {
                store.store(out, "changeit".toCharArray());
            }
        }
    }
}
