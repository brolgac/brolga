import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TimeZone;

/** What the host and the environment decide: names, encodings, the temporary folder, the zone. */
public class HostFacts547 {
    public static void main(String[] args) throws IOException {
        for (String key : new String[] {"os.name", "os.version", "os.arch", "java.io.tmpdir", "file.encoding",
                "native.encoding", "stdout.encoding", "stderr.encoding", "stdin.encoding"}) {
            System.out.println(key + "=" + System.getProperty(key));
        }
        Path file = Files.createTempFile("host", null);
        Files.delete(file);
        System.out.println(file.getParent());
        System.out.println(TimeZone.getDefault().getID());
    }
}
