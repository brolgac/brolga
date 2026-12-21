// A KEM factory whose algorithm comes from a value, and an ML-DSA signature.
import java.security.KeyPairGenerator;
import java.security.Signature;
import javax.crypto.KEM;

public class PostQuantum {
    public static void main(String[] args) throws Exception {
        String algorithm = args.length == 0 ? "ML-KEM" : args[0];
        var kem = KEM.getInstance(algorithm);
        var pair = KeyPairGenerator.getInstance("ML-KEM").generateKeyPair();
        var sender = kem.newEncapsulator(pair.getPublic());
        System.out.println(sender.encapsulate().key().getEncoded().length);
        var signer = Signature.getInstance("ML-DSA");
        signer.initSign(KeyPairGenerator.getInstance("ML-DSA").generateKeyPair().getPrivate());
        System.out.println(signer.sign().length > 0);
    }
}
