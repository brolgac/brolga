package java.net;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

import brolga.internal.Resources;

/**
 * An embedded resource, a {@link URLConnection} as documented. It has no header fields, and no
 * time of last change, since a build holds none.
 */
final class ResourceUrlConnection extends URLConnection {
    private byte[] bytes;

    ResourceUrlConnection(URL url) {
        super(url);
    }

    /** The resource's name: the file without its slash and with its escapes taken. */
    private String name() {
        String file = url.getFile();
        return file.startsWith("/") ? UrlSyntax.decode(file.substring(1)) : null;
    }

    @Override
    public void connect() throws IOException {
        if (connected) {
            return;
        }
        String name = name();
        String entry = url.getAuthority();
        bytes = name == null ? null
                : Resources.bytes(name, entry == null || entry.isEmpty() ? null : entry);
        if (bytes == null) {
            throw new FileNotFoundException("Resource not found: " + url);
        }
        connected = true;
    }

    /** A new stream each time, of the kind {@code getResourceAsStream} gives. */
    @Override
    public InputStream getInputStream() throws IOException {
        connect();
        return Resources.stream(bytes);
    }

    @Override
    public long getContentLengthLong() {
        try {
            connect();
        } catch (IOException ignored) {
            return -1;
        }
        return bytes.length;
    }

    /** The name's type, even of a resource that is not there, else the first bytes'. */
    @Override
    public String getContentType() {
        String name = name();
        String type = name == null ? null : guessContentTypeFromName(name);
        if (type == null) {
            try {
                connect();
                type = guessContentTypeFromStream(new ByteArrayInputStream(bytes));
            } catch (IOException ignored) {
                // What is not there has no bytes to tell.
            }
        }
        return type == null ? "content/unknown" : type;
    }
}
