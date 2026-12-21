package ftd;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.spi.FileTypeDetector;

/** Knows {@code .zzz} and {@code .txt}, and fails for {@code .io}. */
public class Zzz extends FileTypeDetector {
    public Zzz() {
        System.out.println("new Zzz");
    }

    @Override
    public String probeContentType(Path path) throws IOException {
        System.out.println("Zzz asked " + path);
        String name = path.toString();
        if (name.endsWith(".io")) {
            throw new IOException("no answer for " + name);
        }
        return name.endsWith(".zzz") || name.endsWith(".txt") ? "Application/X-ZZZ; q=1" : null;
    }
}
