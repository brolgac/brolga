package brolga.internal.httpclient;

import brolga.internal.http.Grammar;
import java.io.IOException;
import java.net.CookieHandler;
import java.util.List;
import java.util.Map;

/** A client's cookie handler: asked before each request and told of each answer. */
final class Cookies {
    final CookieHandler handler;

    Cookies(CookieHandler handler) {
        this.handler = handler;
    }

    /**
     * The request's head with the handler's {@code Cookie} and {@code Cookie2} values, others being
     * passed over. A {@code Cookie2} of the request's own stands instead of the handler's. A value
     * that cannot be a field is left out (probes `HcCookie3` and `HcCookie6`).
     */
    byte[] head(Message message) throws IOException {
        // The handler's cookies are stored credentials (RFC 9110, 9.3.8).
        if (!Grammar.mayCarryCredentials(message.method)) {
            return message.head;
        }
        Map<String, List<String>> answer =
                handler.get(message.uri, message.request.headers().map());
        StringBuilder second = new StringBuilder();
        StringBuilder first = null;
        for (Map.Entry<String, List<String>> field : answer.entrySet()) {
            boolean one = field.getKey().equalsIgnoreCase(Grammar.COOKIE);
            if (!one && (message.ownCookie2 || !field.getKey().equalsIgnoreCase(Grammar.COOKIE2))) {
                continue;
            }
            for (String value : field.getValue()) {
                if (!sendable(value)) {
                    continue;
                }
                if (one) {
                    if (first == null) {
                        first = new StringBuilder(value);
                    } else {
                        first.append("; ").append(value);
                    }
                } else {
                    second.append(Grammar.COOKIE2 + ": ").append(value).append("\r\n");
                }
            }
        }
        return message.head(second.toString(), first == null ? null : first.toString());
    }

    /** What {@code put} throws comes out as an {@code IOException}. */
    void answered(Message message, AnswerReader.Head answer) throws IOException {
        try {
            handler.put(message.uri, answer.headers().map());
        } catch (RuntimeException failed) {
            throw new IOException(failed);
        }
    }

    private static boolean sendable(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '\t' && (c < ' ' || c >= 127)) {
                return false;
            }
        }
        return true;
    }
}
