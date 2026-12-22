import java.util.zip.ZipFile;

/** Missing: {@code java.util.zip.ZipFile}. */
public class ZipFiles {
    public static void main(String[] args) throws Exception {
        try (ZipFile zip = new ZipFile("archive.zip")) {
            System.out.println(zip.size());
        }
    }
}
