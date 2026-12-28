import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** A request that is sent again has the cookie fields it had at first, whoever gave them. */
public class UrlHttpCookiesResent {
    static final List<String> heads = new CopyOnWriteArrayList<>();
    static int asked;

    static String line(InputStream in) throws IOException {
        var text = new ByteArrayOutputStream();
        for (int c; (c = in.read()) >= 0;) {
            if (c == '\n') {
                return text.toString(StandardCharsets.UTF_8).replace("\r", "");
            }
            text.write(c);
        }
        return null;
    }

    /** Leaves each connection's second request unanswered, and answers every other. */
    static void serve(ServerSocket listener) {
        try {
            while (true) {
                try (var socket = listener.accept()) {
                    var in = new BufferedInputStream(socket.getInputStream());
                    for (int count = 1; line(in) != null; count++) {
                        var head = new StringBuilder();
                        for (String field; (field = line(in)) != null && !field.isEmpty();) {
                            head.append(field).append(" | ");
                        }
                        heads.add(head.toString());
                        if (count == 2) {
                            break;
                        }
                        socket.getOutputStream().write(
                                "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".getBytes());
                    }
                }
            }
        } catch (IOException ended) {
        }
    }

    static void handler(Map<String, List<String>> answer) {
        CookieHandler.setDefault(answer == null ? null : new CookieHandler() {
            @Override
            public Map<String, List<String>> get(URI uri, Map<String, List<String>> fields) {
                asked++;
                return answer;
            }

            @Override
            public void put(URI uri, Map<String, List<String>> fields) {
            }
        });
    }

    public static void main(String[] args) throws Exception {
        var listener = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        var serving = new Thread(() -> serve(listener));
        serving.setDaemon(true);
        serving.start();
        var url = URI.create("http://127.0.0.1:" + listener.getLocalPort() + "/").toURL();

        // Pairs of a name and a value.
        String[][] programs = {{}, {"Cookie", "a=1"}, {"cookie", "a=1", "Cookie", "b=2"},
            {"Cookie", null}, {"Cookie", "a=1", "Cookie", null}, {"Cookie", ""},
            {"Cookie2", "v=1"}, {"Cookie", "a=1", "Cookie2", "v=1"}};
        var answers = new ArrayList<Map<String, List<String>>>();
        answers.add(null);
        answers.add(Map.of());
        answers.add(Map.of("Cookie", List.of()));
        answers.add(Map.of("Cookie", List.of("h=1", "i=2")));
        answers.add(Map.of("cookie", List.of("h=1")));
        answers.add(Map.of("Cookie2", List.of("w=1")));
        for (var answer : answers) {
            for (String[] program : programs) {
                handler(null);
                // Makes the kept connection whose next request gets no answer.
                url.openConnection().getInputStream().readAllBytes();
                heads.clear();
                asked = 0;
                handler(answer);
                var connection = url.openConnection();
                for (int i = 0; i < program.length; i += 2) {
                    connection.addRequestProperty(program[i], program[i + 1]);
                }
                connection.getInputStream().readAllBytes();
                ((HttpURLConnection) connection).disconnect();
                System.out.println(answer + " " + Arrays.toString(program) + ": asked " + asked
                        + ", sent " + heads.size() + ", alike " + heads.get(0).equals(heads.get(1)));
                // A field without a value is written otherwise than on the JVM.
                if (Arrays.asList(program).contains(null)) {
                    continue;
                }
                System.out.println("  " + heads.get(1).replaceAll("127\\.0\\.0\\.1:\\d+", "H")
                        .replaceAll("Java/[\\d._]+", "Java/V"));
            }
        }
        System.exit(0);
    }
}
