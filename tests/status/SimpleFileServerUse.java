import com.sun.net.httpserver.SimpleFileServer;
import java.net.InetSocketAddress;
import java.nio.file.Path;

public class SimpleFileServerUse {
    public static void main(String[] args) {
        System.out.println(SimpleFileServer.createFileServer(new InetSocketAddress(0),
                Path.of("").toAbsolutePath(), SimpleFileServer.OutputLevel.NONE));
    }
}
