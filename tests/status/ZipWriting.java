import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Missing: {@code java.util.zip.ZipOutputStream}. */
public class ZipWriting {
    public static void main(String[] args) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("a"));
        }
        System.out.println(bytes.size());
    }
}
