import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * A server is named by the subject alternative names of its certificate, never by the common name
 * (RFC 9525, section 2; RFC 9110, section 4.3.4). This library's own rule: compiled runs only.
 * The peers are those of {@code tests/tls/common-name-server.py}.
 */
public class TlsCommonName {
    /** A certificate, the host asked for, and what the refusal says; null where it is accepted. */
    record Case(String certificate, String host, String refusal) {}

    static final String NAME = "hostname mismatch";
    static final String ADDRESS = "IP address mismatch";

    /** The chain is refused, before any name is asked about. */
    static final String CONSTRAINT = "permitted subtree violation";

    static final Case[] CASES = {
        // The authority's DNS constraint is not applied to the common name, elsewhere.invalid,
        // which names no server; its IP constraint is applied to the address.
        new Case("under-constrained-here", "127.0.0.1", null),
        new Case("under-constrained-away", "127.0.0.1", CONSTRAINT),
        new Case("good", "localhost", null),
        new Case("good", "127.0.0.1", null),
        new Case("san-only-fits", "localhost", null),
        new Case("san-only-fits", "127.0.0.1", null),
        new Case("wrong-name", "localhost", NAME),
        new Case("cn-only", "localhost", NAME),
        new Case("cn-ip-san", "localhost", NAME),
        new Case("cn-email-san", "localhost", NAME),
        new Case("cn-uri-san", "localhost", NAME),
        new Case("cn-other-dns", "localhost", NAME),
        new Case("cn-wildcard", "one.example.test", NAME),
        new Case("cn-address", "127.0.0.1", ADDRESS),
        new Case("cn-address-dns", "127.0.0.1", ADDRESS),
    };

    static int port(String name) {
        return Integer.parseInt(System.getenv("TLS_" + name.toUpperCase() + "_PORT"));
    }

    static void require(boolean holds, String what) {
        if (!holds) {
            throw new AssertionError(what);
        }
    }

    static void judge(Case asked, String way, IOException thrown) {
        String what = asked + " by " + way + ": " + thrown;
        if (asked.refusal == null) {
            require(thrown == null, what);
        } else {
            require(thrown != null && thrown.getClass() == SSLHandshakeException.class
                    && thrown.getMessage().contains(asked.refusal), what);
        }
    }

    static void socket(Case asked) {
        IOException thrown = null;
        try (var socket = (SSLSocket) SSLSocketFactory.getDefault()
                .createSocket(asked.host, port(asked.certificate))) {
            socket.startHandshake();
            socket.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".getBytes());
            require(new String(socket.getInputStream().readAllBytes()).endsWith("ok"),
                    asked + ": no answer");
        } catch (IOException refused) {
            thrown = refused;
        }
        judge(asked, "SSLSocket", thrown);
    }

    static URI uri(Case asked) {
        return URI.create("https://" + asked.host + ":" + port(asked.certificate) + "/");
    }

    static void client(Case asked, boolean tunnel) throws InterruptedException {
        var builder = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1);
        if (tunnel) {
            builder.proxy(ProxySelector.of(new InetSocketAddress("127.0.0.1", port("proxy"))));
        }
        IOException thrown = null;
        try (var client = builder.build()) {
            var answer = client.send(HttpRequest.newBuilder(uri(asked)).build(),
                    HttpResponse.BodyHandlers.ofString());
            require(answer.body().equals("ok"), asked + ": " + answer.body());
        } catch (IOException refused) {
            thrown = refused;
        }
        judge(asked, tunnel ? "HttpClient through a tunnel" : "HttpClient", thrown);
    }

    static HttpURLConnection open(Case asked, boolean tunnel) throws IOException {
        var proxy = tunnel
                ? new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", port("proxy")))
                : Proxy.NO_PROXY;
        return (HttpURLConnection) uri(asked).toURL().openConnection(proxy);
    }

    static void url(Case asked, boolean tunnel) {
        IOException thrown = null;
        try {
            require(open(asked, tunnel).getResponseCode() == 200, asked + ": no answer");
        } catch (IOException refused) {
            thrown = refused;
        }
        judge(asked, tunnel ? "URL through a tunnel" : "URL", thrown);
    }

    /**
     * With a verifier of the program's the name is checked after the handshake, and the verifier
     * is asked only about a certificate that does not name the host.
     */
    static void verified(Case asked, boolean tunnel) throws IOException {
        var connection = (HttpsURLConnection) open(asked, tunnel);
        int[] calls = {0};
        connection.setHostnameVerifier((host, session) -> {
            calls[0]++;
            return false;
        });
        String outcome;
        try {
            outcome = "" + connection.getResponseCode();
        } catch (IOException refused) {
            outcome = refused.getMessage();
        }
        boolean wrongName = asked.refusal != null && !asked.refusal.equals(CONSTRAINT);
        boolean expected = wrongName
                ? outcome.equals("Wrong HTTPS hostname: should be <" + asked.host + ">")
                : asked.refusal == null ? outcome.equals("200") : outcome.contains(asked.refusal);
        require(expected && calls[0] == (wrongName ? 1 : 0),
                asked + " with a verifier, asked " + calls[0] + " times: " + outcome);
    }

    public static void main(String[] args) throws Exception {
        if (!System.getProperty("java.vm.name").equals("brolgac")) {
            return;
        }
        for (Case asked : CASES) {
            socket(asked);
            client(asked, false);
            url(asked, false);
            verified(asked, false);
            if (asked.certificate.equals("cn-only") || asked.certificate.equals("san-only-fits")) {
                client(asked, true);
                url(asked, true);
                verified(asked, true);
            }
        }
    }
}
