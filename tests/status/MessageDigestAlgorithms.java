import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public class MessageDigestAlgorithms {
    public static void main(String[] args) {
        for (String name : new String[]{
                "MD2", "SHA3-224", "SHA3-256", "SHA3-384", "SHA3-512", "SHAKE128-256", "SHAKE256-512",
                "SHAKE128", "SHAKE256"
        }) {
            try {
                MessageDigest md = MessageDigest.getInstance(name);
                System.out.println(name + ": " + md.getDigestLength());
            } catch (NoSuchAlgorithmException e) {
                System.out.println(name + ": missing");
            }
        }
    }
}
