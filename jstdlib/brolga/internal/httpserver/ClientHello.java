package brolga.internal.httpserver;

import java.io.EOFException;
import java.io.IOException;
import java.util.Arrays;
import java.util.BitSet;

/**
 * What a TLS client sends first, and what a server without a certificate answers. The layouts are
 * those of RFC 8446, 4.1.2, 4.2.1 and 5.1, of RFC 5246, 7.4.1.2, and for the old form of hello of
 * RFC 5246, appendix E.2. The alert for each case, and each limit, is what a probe of a JVM's
 * HttpsServer with the default context showed (fixture HttpsServerRefusals). The JVM puts the
 * alert that ends a good TLS 1.3 hello under keys it has agreed with the client; here it is the
 * same alert in the clear, as RFC 8446, 6, has it before there are keys.
 */
final class ClientHello {
    // The record types of RFC 8446, 5.1.
    private static final int CHANGE_CIPHER_SPEC = 20;
    private static final int ALERT = 21;
    private static final int HANDSHAKE = 22;
    private static final int APPLICATION_DATA = 23;
    // The alerts of RFC 8446, 6.
    private static final int CLOSE_NOTIFY = 0;
    private static final int UNEXPECTED_MESSAGE = 10;
    private static final int HANDSHAKE_FAILURE = 40;
    private static final int ILLEGAL_PARAMETER = 47;
    private static final int DECODE_ERROR = 50;
    private static final int PROTOCOL_VERSION = 70;
    private static final int INTERNAL_ERROR = 80;
    private static final int USER_CANCELED = 90;
    private static final int MISSING_EXTENSION = 109;
    // The extensions of RFC 8446, 4.2.
    private static final int SUPPORTED_GROUPS = 10;
    private static final int SIGNATURE_ALGORITHMS = 13;
    private static final int SUPPORTED_VERSIONS = 43;
    private static final int KEY_SHARE = 51;

    /** A longer record is refused at its header. */
    private static final int LONGEST_RECORD = 33088;
    /** The default of jdk.tls.maxHandshakeMessageSize (JSSE Reference Guide). */
    private static final int LONGEST_MESSAGE = 32768;

    private final Connection connection;
    private final long end;
    private final Offer offer;
    /** The handshake message: a byte of type, three of length, and the body. */
    private byte[] message = new byte[64];
    private int length;
    /** Whether the client has sent anything. */
    private boolean begun;
    /** Where the reading of the message stands, and where the part being read ends. */
    private int at;
    private int limit;

    /** Why a message is not to be read further. */
    private static final class Malformed extends IOException {
        private final int alert;

        private Malformed(int alert) {
            this.alert = alert;
        }
    }

    ClientHello(Connection connection, long end, Offer offer) {
        this.connection = connection;
        this.end = end;
        this.offer = offer;
    }

    /**
     * The bytes to send before closing, which may be none. It waits for the client until
     * {@code end}, and then throws.
     */
    byte[] answer() throws IOException {
        try {
            return records();
        } catch (EOFException cutShort) {
            if (!begun) {
                return new byte[0];
            }
            // Two warnings: user_canceled and then close_notify.
            return new byte[] {ALERT, 3, 3, 0, 2, 1, USER_CANCELED, ALERT, 3, 3, 0, 2, 1,
                    CLOSE_NOTIFY};
        } catch (Malformed refused) {
            return fatal(refused.alert);
        }
    }

    private static byte[] fatal(int alert) {
        return new byte[] {ALERT, 3, 3, 0, 2, 2, (byte) alert};
    }

    private int next() throws IOException {
        int value = connection.readByte(end);
        if (value < 0) {
            throw new EOFException();
        }
        begun = true;
        return value;
    }

    private void pass(int count) throws IOException {
        for (int i = 0; i < count; i++) {
            next();
        }
    }

    /** Takes records until a handshake message is whole. */
    private byte[] records() throws IOException {
        while (true) {
            int type = next();
            int major = next();
            int minor = next();
            int size = next() << 8;
            size |= next();
            if (length == 0 && type >= 0x80) {
                return old(type, major, minor, size);
            }
            require(type >= CHANGE_CIPHER_SPEC && type <= APPLICATION_DATA && major >= 3,
                    INTERNAL_ERROR);
            require(size <= LONGEST_RECORD, UNEXPECTED_MESSAGE);
            // Nothing may come between the parts of a message.
            require(length == 0 || type == HANDSHAKE, UNEXPECTED_MESSAGE);
            require(type != CHANGE_CIPHER_SPEC && type != APPLICATION_DATA, INTERNAL_ERROR);
            if (type == ALERT) {
                byte[] answer = alert(size);
                if (answer != null) {
                    return answer;
                }
                continue;
            }
            require(size > 0, UNEXPECTED_MESSAGE);
            for (int i = 0; i < size; i++) {
                add(next());
                if (length < 4) {
                    continue;
                }
                require(waitedFor(message[0] & 0xff), UNEXPECTED_MESSAGE);
                int body = (message[1] & 0xff) << 16 | (message[2] & 0xff) << 8 | message[3] & 0xff;
                require(body <= LONGEST_MESSAGE, UNEXPECTED_MESSAGE);
                if (length == 4 + body) {
                    // 1 is client_hello.
                    require(message[0] == 1, UNEXPECTED_MESSAGE);
                    return hello();
                }
            }
        }
    }

    /**
     * Whether a message of this type is read to its end before it is refused. A probe of each of
     * the 256 types: a JVM refuses the others once it has the four bytes in front of the body.
     */
    private static boolean waitedFor(int type) {
        return type <= 26 && type != 6 && type != 7 && type != 18 && type != 19 || type == 254;
    }

    /** Keeps a byte of the message, which counts as a byte of a request head does. */
    private void add(int value) throws IOException {
        if (length == message.length) {
            connection.hold(message.length);
            message = Arrays.copyOf(message, message.length * 2);
        }
        message[length++] = (byte) value;
    }

    /** What an alert from the client gets, or null when the client goes on. */
    private byte[] alert(int size) throws IOException {
        if (size != 2) {
            pass(size);
            return fatal(ILLEGAL_PARAMETER);
        }
        int level = next();
        int description = next();
        if (description == CLOSE_NOTIFY) {
            return new byte[] {ALERT, 3, 3, 0, 2, 1, CLOSE_NOTIFY};
        }
        if (description == USER_CANCELED) {
            return null;
        }
        // Level 2 is fatal, after which nothing is said.
        return level == 2 ? new byte[0] : fatal(HANDSHAKE_FAILURE);
    }

    /**
     * The old form of hello: a length in two bytes with the top bit set, then the message type,
     * the version, and the rest.
     */
    private byte[] old(int high, int low, int messageType, int version) throws IOException {
        // A probe of each of the 256 types: 1 is a hello, 4 is read to its end and then refused
        // as out of place, and any other is refused at once.
        require(messageType == 1 || messageType == 4, INTERNAL_ERROR);
        int size = (high & 0x7f) << 8 | low;
        // The type and the version are already read.
        pass(size - 3);
        require(version >> 8 >= 3, INTERNAL_ERROR);
        require(messageType == 1, UNEXPECTED_MESSAGE);
        // The version counts only where the program has asked for this form, and then the hello
        // must have room for its type, version and three lengths, nine bytes.
        if (offer.ssl2Hello()) {
            require(size >= 9, INTERNAL_ERROR);
            return fatal(version < 0x0303 ? PROTOCOL_VERSION : HANDSHAKE_FAILURE);
        }
        return fatal(HANDSHAKE_FAILURE);
    }

    private static void require(boolean holds, int alert) throws Malformed {
        if (!holds) {
            throw new Malformed(alert);
        }
    }

    private int u8() throws Malformed {
        require(at < limit, DECODE_ERROR);
        return message[at++] & 0xff;
    }

    private int u16() throws Malformed {
        int high = u8();
        return high << 8 | u8();
    }

    private void skip(int count) throws Malformed {
        require(count <= limit - at, DECODE_ERROR);
        at += count;
    }

    /** Reads a whole ClientHello and gives the alert that ends it. */
    private byte[] hello() throws Malformed {
        at = 4;
        limit = length;
        int legacy = u16();
        skip(32);
        int session = u8();
        require(session <= 32, ILLEGAL_PARAMETER);
        skip(session);
        int suites = u16();
        require(suites > 0 && suites % 2 == 0, ILLEGAL_PARAMETER);
        skip(suites);
        skip(u8());
        BitSet seen = new BitSet();
        boolean listed13 = false;
        boolean listed12 = false;
        if (at < length) {
            int total = u16();
            require(total <= length - at, DECODE_ERROR);
            limit = at + total;
            while (at < limit) {
                require(limit - at >= 4, INTERNAL_ERROR);
                int extension = u16();
                int size = u16();
                require(size <= limit - at, DECODE_ERROR);
                // RFC 8446, 4.2: no two of one type.
                require(!seen.get(extension), ILLEGAL_PARAMETER);
                seen.set(extension);
                if (extension != SUPPORTED_VERSIONS) {
                    skip(size);
                    continue;
                }
                require(size > 0, DECODE_ERROR);
                int list = u8();
                require(list <= size - 1, INTERNAL_ERROR);
                require(list == size - 1 && list > 0 && list % 2 == 0, DECODE_ERROR);
                for (int i = 0; i < list; i += 2) {
                    int version = u16();
                    listed13 |= version == 0x0304;
                    listed12 |= version == 0x0303;
                }
            }
        }
        // Without the list the version field speaks, and for no more than TLS 1.2.
        boolean tls13 = offer.tls13() && listed13 && legacy >= 0x0303;
        boolean tls12 = offer.tls12()
                && (seen.get(SUPPORTED_VERSIONS) ? listed12 : legacy >= 0x0303);
        require(tls13 || tls12, PROTOCOL_VERSION);
        // RFC 8446, 9.2: a TLS 1.3 hello without a pre-shared key has these three.
        require(!tls13 || seen.get(SIGNATURE_ALGORITHMS) && seen.get(SUPPORTED_GROUPS)
                && seen.get(KEY_SHARE), MISSING_EXTENSION);
        return fatal(HANDSHAKE_FAILURE);
    }
}
