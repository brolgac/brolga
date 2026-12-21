import java.nio.file.Files;
import java.nio.file.Path;

public class ContentType412 {
    public static void main(String[] args) throws Exception {
        boolean hasTable = Files.exists(Path.of("/etc/mime.types"));
        for (String name : new String[] {"a.txt", "a.html", "a.json", "a.unknown", "a.png",
                "a.zip", "a.xml", "a.java", "a", ".bashrc", "a.TXT", "x.xlsm", "/"}) {
            if (!hasTable && !name.equals("a.unknown") && !name.equals("a")
                    && !name.equals(".bashrc") && !name.equals("/")) {
                continue;
            }
            System.out.println(name + "=" + Files.probeContentType(Path.of(name)));
        }
        try {
            Files.probeContentType(null);
        } catch (Exception e) {
            System.out.println("null=" + e.getClass().getSimpleName() + ":" + e.getMessage());
        }
    }
}
