package ftd;

import java.nio.file.Path;
import java.nio.file.spi.FileTypeDetector;

/** Knows no file. */
public class Silent extends FileTypeDetector {
    public Silent() {
        System.out.println("new Silent");
    }

    @Override
    public String probeContentType(Path path) {
        System.out.println("Silent asked " + path);
        return null;
    }
}
