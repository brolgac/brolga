// Deriving a key with HKDF through javax.crypto.KDF.
import javax.crypto.KDF;
import javax.crypto.spec.HKDFParameterSpec;

public class KeyDerivation {
    public static void main(String[] args) throws Exception {
        var kdf = KDF.getInstance("HKDF-SHA256");
        var spec = HKDFParameterSpec.ofExtract().addIKM(new byte[16]).thenExpand(new byte[0], 16);
        System.out.println(kdf.deriveData(spec).length);
    }
}
