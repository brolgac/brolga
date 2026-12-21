import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;

public class FileChannels {
    public static void main(String[] args) throws IOException {
        System.out.println(FileChannel.open(Path.of("x")));
    }
}
