package relay;

import java.util.Map;

/** A whole request or response. Header names are in lower case. */
final class Message {
    /** The method, target and version of a request; the version, status and reason of a response. */
    final String first;
    final String second;
    final String third;
    final Map<String, String> headers;
    byte[] body = new byte[0];

    Message(String first, String second, String third, Map<String, String> headers) {
        this.first = first;
        this.second = second;
        this.third = third;
        this.headers = headers;
    }

    boolean keepAlive(String version) {
        String connection = headers.get("connection");
        if (version.equals("HTTP/1.0")) {
            return "keep-alive".equalsIgnoreCase(connection);
        }
        return !"close".equalsIgnoreCase(connection);
    }
}
