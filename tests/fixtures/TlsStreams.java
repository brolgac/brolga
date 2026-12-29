import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Every method of a kept stream, and of the socket, in every combination of: the peer's end read,
 * shutdownInput, shutdownOutput and close.
 */
public class TlsStreams {
    interface Call {
        Object on(SSLSocket s, InputStream in, OutputStream out) throws Exception;
    }

    record Method(String name, Call call) {}

    static final Method[] METHODS = {
        new Method("read()", (s, in, out) -> in.read()),
        new Method("read(byte[])", (s, in, out) -> in.read(new byte[4])),
        new Method("read(byte[],int,int)", (s, in, out) -> in.read(new byte[4], 0, 4)),
        new Method("read(byte[0])", (s, in, out) -> in.read(new byte[0])),
        new Method("read(byte[],0,0)", (s, in, out) -> in.read(new byte[4], 0, 0)),
        new Method("read(byte[],-1,1)", (s, in, out) -> in.read(new byte[4], -1, 1)),
        new Method("readAllBytes()", (s, in, out) -> in.readAllBytes().length),
        new Method("readNBytes(0)", (s, in, out) -> in.readNBytes(0).length),
        new Method("readNBytes(2)", (s, in, out) -> in.readNBytes(2).length),
        new Method("readNBytes(byte[],0,2)", (s, in, out) -> in.readNBytes(new byte[2], 0, 2)),
        new Method("readNBytes(byte[],0,0)", (s, in, out) -> in.readNBytes(new byte[2], 0, 0)),
        new Method("skip(0)", (s, in, out) -> in.skip(0)),
        new Method("skip(2)", (s, in, out) -> in.skip(2)),
        new Method("skip(-1)", (s, in, out) -> in.skip(-1)),
        new Method("skipNBytes(0)", (s, in, out) -> { in.skipNBytes(0); return "ok"; }),
        new Method("skipNBytes(2)", (s, in, out) -> { in.skipNBytes(2); return "ok"; }),
        new Method("available()", (s, in, out) -> in.available()),
        new Method("transferTo", (s, in, out) -> in.transferTo(new ByteArrayOutputStream())),
        new Method("markSupported()", (s, in, out) -> in.markSupported()),
        new Method("mark+reset", (s, in, out) -> { in.mark(1); in.reset(); return "ok"; }),
        new Method("in.close()", (s, in, out) -> { in.close(); return s.isClosed(); }),
        new Method("write(int)", (s, in, out) -> { out.write(1); return "ok"; }),
        new Method("write(byte[])", (s, in, out) -> { out.write(new byte[2]); return "ok"; }),
        new Method("write(byte[],int,int)", (s, in, out) -> { out.write(new byte[2], 0, 2); return "ok"; }),
        new Method("write(byte[0])", (s, in, out) -> { out.write(new byte[0]); return "ok"; }),
        new Method("write(byte[],0,0)", (s, in, out) -> { out.write(new byte[2], 0, 0); return "ok"; }),
        new Method("write(byte[],-1,1)", (s, in, out) -> { out.write(new byte[2], -1, 1); return "ok"; }),
        new Method("flush()", (s, in, out) -> { out.flush(); return "ok"; }),
        new Method("out.close()", (s, in, out) -> { out.close(); return s.isClosed(); }),
        new Method("getInputStream()", (s, in, out) -> { s.getInputStream(); return "ok"; }),
        new Method("getOutputStream()", (s, in, out) -> { s.getOutputStream(); return "ok"; }),
        new Method("getSession()", (s, in, out) -> s.getSession().isValid()),
        new Method("startHandshake()", (s, in, out) -> { s.startHandshake(); return "ok"; }),
        new Method("shutdownInput()", (s, in, out) -> { s.shutdownInput(); return "ok"; }),
        new Method("shutdownOutput()", (s, in, out) -> { s.shutdownOutput(); return "ok"; }),
        new Method("close()", (s, in, out) -> { s.close(); return "ok"; }),
        new Method("flags", (s, in, out) -> s.isClosed() + " " + s.isInputShutdown() + " " + s.isOutputShutdown()),
    };

    static String outcome(Call call, SSLSocket s, InputStream in, OutputStream out) {
        try {
            return String.valueOf(call.on(s, in, out));
        } catch (IOException failed) {
            return "IOException";
        } catch (Exception failed) {
            return failed.getClass().getSimpleName();
        }
    }

    static final boolean COMPILED = System.getProperty("java.vm.name").equals("brolgac");

    /**
     * Where this library differs from the JVM, by name: the JVM's answer and ours, or null where
     * they are the same. After close(), what reads or asks refuses, as a plain Socket's streams and
     * methods do, and so does flush().
     */
    static String[] differs(String method, boolean end, boolean shutIn, boolean shutOut,
            boolean closed) {
        if (closed) {
            return switch (method) {
                case "read()", "read(byte[])", "read(byte[],int,int)" -> new String[] {"-1", "IOException"};
                case "readAllBytes()", "readNBytes(2)", "readNBytes(byte[],0,2)", "skip(2)",
                        "available()", "transferTo" -> new String[] {"0", "IOException"};
                case "flush()", "shutdownInput()", "shutdownOutput()" -> new String[] {"ok", "IOException"};
                // The JVM calls both halves shut once closed.
                case "flags" -> shutIn && shutOut ? null
                        : new String[] {"true true true", "true " + shutIn + " " + shutOut};
                default -> null;
            };
        }
        // Only one handshake: a second is refused.
        if (method.equals("startHandshake()") && !end && !shutIn && !shutOut) {
            return new String[] {"ok", "IOException"};
        }
        // The JVM gives no new input stream once the peer's end is read.
        if (method.equals("getInputStream()") && end && !shutIn) {
            return new String[] {"IOException", "ok"};
        }
        return null;
    }

    public static void main(String[] args) throws Exception {
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        for (int state = 0; state < 16; state++) {
            boolean end = (state & 1) != 0, shutIn = (state & 2) != 0;
            boolean shutOut = (state & 4) != 0, closed = (state & 8) != 0;
            String name = (end ? "end " : "") + (shutIn ? "shutdownInput " : "")
                    + (shutOut ? "shutdownOutput " : "") + (closed ? "close " : "");
            for (Method method : METHODS) {
                String peer = System.getenv(end ? "TLS_ENDED_PORT" : "TLS_OPEN_PORT");
                try (SSLSocket s = (SSLSocket) factory.createSocket("localhost", Integer.parseInt(peer))) {
                    s.setSoTimeout(60_000);
                    InputStream in = s.getInputStream();
                    OutputStream out = s.getOutputStream();
                    if (end) {
                        if (in.readNBytes(6).length != 6 || in.read() != -1) {
                            throw new AssertionError("no end");
                        }
                    } else if (in.read() != 'a') {
                        throw new AssertionError("no data");
                    }
                    // Without the peer's close_notify this throws, after shutting the input.
                    if (shutIn) {
                        outcome((a, b, c) -> { a.shutdownInput(); return "ok"; }, s, in, out);
                    }
                    if (shutOut) {
                        outcome((a, b, c) -> { a.shutdownOutput(); return "ok"; }, s, in, out);
                    }
                    // Short only for the call under test, which may wait for a silent peer.
                    s.setSoTimeout(500);
                    if (closed) {
                        s.close();
                    }
                    String got = outcome(method.call(), s, in, out);
                    String[] known = differs(method.name(), end, shutIn, shutOut, closed);
                    if (known != null) {
                        String expected = known[COMPILED ? 1 : 0];
                        if (!got.equals(expected)) {
                            throw new AssertionError(name + method.name() + ": " + got);
                        }
                        got = "differs";
                    }
                    System.out.println("[" + name.trim() + "] " + method.name() + ": " + got);
                }
            }
        }
    }
}
