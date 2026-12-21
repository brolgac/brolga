package java.util;

import java.io.IOException;

/**
 * Thrown by {@link Properties#loadFromXML} when its input is not a properties document. As the API
 * documentation says, the exception's message is its cause's {@code toString()} when it is made
 * from a cause.
 */
public class InvalidPropertiesFormatException extends IOException {
    public InvalidPropertiesFormatException(Throwable cause) {
        super(cause == null ? null : cause.toString(), cause);
    }

    public InvalidPropertiesFormatException(String message) {
        super(message);
    }
}
