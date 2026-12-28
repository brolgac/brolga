import java.io.*;
import java.net.*;
import java.util.*;

/**
 * A streamed body whose kept proxy connection ended while it waited goes by another route, with that
 * route's head. The peers are the test's: {@code args} are the streaming mode and their ports.
 */
public class UrlHttpStaleUpload {
    public static void main(String[] args) throws Exception {
        var proxy = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", Integer.parseInt(args[1])));
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                return List.of(proxy, Proxy.NO_PROXY);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress address, IOException failed) {
                System.out.println("connectFailed " + uri.getPath());
            }
        });
        Authenticator.setDefault(new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication("proxy", "pass".toCharArray());
            }
        });
        String origin = "http://127.0.0.1:" + args[2];
        get(URI.create(origin + "/one").toURL());
        // Time for the proxy's end to arrive, with no call that lets another thread run.
        for (long until = System.nanoTime() + 500_000_000L; System.nanoTime() < until;) {
        }
        var upload = (HttpURLConnection) URI.create(origin + "/two").toURL().openConnection();
        upload.setRequestMethod("POST");
        upload.setDoOutput(true);
        // For the proxy that the body was first meant for, and no other route.
        upload.setRequestProperty("Proxy-Authorization", "Basic bWluZQ==");
        if (args[0].equals("fixed")) {
            upload.setFixedLengthStreamingMode(6);
        } else {
            upload.setChunkedStreamingMode(64);
        }
        try (var out = upload.getOutputStream()) {
            out.write("secret".getBytes());
        }
        System.out.println(upload.getResponseCode() + " "
                + new String(upload.getInputStream().readAllBytes()));
    }

    static void get(URL url) throws IOException {
        var connection = (HttpURLConnection) url.openConnection();
        System.out.println(connection.getResponseCode() + " "
                + new String(connection.getInputStream().readAllBytes()));
    }
}
