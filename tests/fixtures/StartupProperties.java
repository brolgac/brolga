import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * The default charset and the temporary folder come from the properties the program started with.
 * So does the date line {@code Properties.store} writes when {@code java.properties.date} is set.
 * Setting any of these properties in the program changes what {@code getProperty} returns and
 * nothing else.
 */
public class StartupProperties {
    public static void main(String[] args) throws IOException {
        String tmp = System.getProperty("java.io.tmpdir");
        System.out.println("store date line = " + storeDateLine());
        System.setProperty("java.properties.date", "set later");
        System.out.println("file.encoding = " + System.getProperty("file.encoding"));
        System.out.println("charset at start = " + Charset.defaultCharset());
        System.setProperty("file.encoding", "UTF-16");
        System.setProperty("java.io.tmpdir", "/var/tmp");
        System.out.println("file.encoding after set = " + System.getProperty("file.encoding"));
        System.out.println("charset after set = " + Charset.defaultCharset());
        Path file = Files.createTempFile("pre", ".tmp");
        Path dir = Files.createTempDirectory("dir");
        System.out.println("file in the starting folder: " + file.getParent().toString().equals(tmp));
        System.out.println("directory in the starting folder: " + dir.getParent().toString().equals(tmp));
        Files.delete(file);
        Files.delete(dir);
        System.out.println("store date line after set = " + storeDateLine());
    }

    static String storeDateLine() throws IOException {
        StringWriter w = new StringWriter();
        new Properties().store(w, null);
        String text = w.toString();
        return text.matches("#\\w{3} \\w{3} .*\\d{4}\n") ? "<date>" : text.replace("\n", "|");
    }
}
