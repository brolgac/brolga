import java.util.zip.ZipError;

/** Missing: {@code java.util.zip.ZipError}. */
public class ZipErrors {
    public static void main(String[] args) {
        System.out.println(new ZipError("a").getMessage());
    }
}
