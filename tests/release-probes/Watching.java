import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;

public class Watching {
    public static void main(String[] args) throws IOException {
        System.out.println(Path.of(".").register(null, StandardWatchEventKinds.ENTRY_CREATE));
    }
}
