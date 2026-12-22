import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class OpenFileLimit {
    public static void main(String[] args) throws IOException {
        int wanted = Integer.parseInt(System.getenv("MODE"));
        List<FileInputStream> open = new ArrayList<>();
        try {
            while (open.size() < wanted) {
                open.add(new FileInputStream("/dev/null"));
            }
            System.out.println("opened " + open.size());
        } catch (IOException e) {
            // A JVM holds descriptors of its own, so the exact count differs.
            System.out.println("over 400: " + (open.size() > 400) + ", then " + e);
        }

        // Reading the limits below needs a free descriptor, and so does LeakSanitizer at exit.
        for (FileInputStream stream : open) {
            stream.close();
        }

        Path limits = Path.of("/proc/self/limits");
        if (Files.exists(limits)) {
            for (String line : Files.readAllLines(limits)) {
                if (line.startsWith("Max open files")) {
                    System.out.println(line);
                }
            }
        }
    }
}
