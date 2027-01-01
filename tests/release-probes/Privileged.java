import java.util.ArrayList;
import java.util.List;

// Allocates a few objects and ends with status 0, unless the runtime reads a bad variable. Also
// prints the environment variables that its arguments name.
public class Privileged {
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--tls")) {
            // The factory loads the library before trying the loopback connection.
            try (var socket = javax.net.ssl.SSLSocketFactory.getDefault().createSocket("127.0.0.1", 0)) {
                throw new AssertionError("unexpected listener on port 0");
            } catch (javax.net.ssl.SSLException failure) {
                System.out.println(failure.getMessage());
            } catch (java.net.SocketException reachedTransport) {
                System.out.println("TLS reached transport");
            }
            return;
        }
        List<String> words = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            words.add("word" + i);
        }
        System.out.println(words.size());
        for (String name : args) {
            System.out.println(name + "=" + System.getenv(name));
        }
    }
}
