import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The characters that the JVM leaves plain in the address of a jar's entry. Prints them in one
 * line, and in a second one each character whose address is neither plain nor {@code %xx}.
 */
public class ResourceAddressCharacters {
    public static void main(String[] args) throws Exception {
        Path jar = Files.createTempFile("plain", ".jar");
        try (var out = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (char c = 1; c < 128; c++) {
                if (c != '/') {
                    out.putNextEntry(new ZipEntry("n" + c + "x"));
                    out.write(1);
                    out.closeEntry();
                }
            }
        }
        var plain = new StringBuilder();
        var other = new StringBuilder();
        try (var loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
            for (char c = 1; c < 128; c++) {
                if (c == '/') {
                    continue;
                }
                URL url = loader.getResource("n" + c + "x");
                String end = url == null ? "null"
                        : url.toString().substring(url.toString().indexOf("!/") + 3);
                if (end.equals(c + "x")) {
                    plain.append(c);
                } else if (!end.equals(String.format("%%%02xx", (int) c))) {
                    other.append((int) c).append('=').append(end).append(' ');
                }
            }
        }
        System.out.println("plain " + plain);
        System.out.println("other " + other);
        Files.delete(jar);
    }
}
