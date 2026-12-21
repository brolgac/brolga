import javax.crypto.Cipher;

/** Missing: {@code javax.crypto} ciphers and secret keys. */
public class CryptoCipher {
    public static void main(String[] args) throws Exception {
        String transformation = args.length == 0 ? "AES/GCM/NoPadding" : args[0];
        System.out.println(Cipher.getInstance(transformation).getAlgorithm());
    }
}
