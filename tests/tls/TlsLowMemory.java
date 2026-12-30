import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Arrays;
import java.util.TreeMap;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * OpenSSL gets no memory at one allocation of a connection, or from there on. The connection then
 * works or ends with an exception; it never gives wrong or cut data, never takes a peer it would
 * have refused, and the next one works. {@code low-memory.c} makes the allocations fail.
 *
 * <p>Arguments: HOST PORT STEP [REASON] tries every STEP-th allocation of a connection to HOST. A
 * REASON is what the exception says for a peer that is refused; without one the peer is accepted.
 * The library is set up before the first failure.
 */
@SuppressWarnings("restricted")
public class TlsLowMemory {
    static final MethodHandle FAIL_AT, ALLOCATIONS, VERSION;

    static {
        Linker linker = Linker.nativeLinker();
        SymbolLookup library = SymbolLookup.libraryLookup(System.getenv("LD_PRELOAD"), Arena.global());
        FAIL_AT = linker.downcallHandle(library.findOrThrow("tls_fail_at"),
                FunctionDescriptor.ofVoid(ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT));
        ALLOCATIONS = linker.downcallHandle(library.findOrThrow("tls_allocations"),
                FunctionDescriptor.of(ValueLayout.JAVA_LONG));
        VERSION = linker.downcallHandle(library.findOrThrow("tls_version"),
                FunctionDescriptor.of(ValueLayout.JAVA_LONG));
    }

    /** What the last attempt that failed threw. */
    static Throwable last;

    /** The allocation that fails, or 0. */
    static long failing;

    /** The reason for a chain whose root is unknown. OpenSSL 3.5 and later are asked about it. */
    static final String NO_ROOT = "issuer certificate";

    static final byte[] SENT = new byte[16384], ANSWER = new byte[16384];

    static {
        Arrays.fill(SENT, (byte) '*');
        for (int i = 0; i < ANSWER.length; i++) {
            ANSWER[i] = (byte) i;
        }
    }

    static String attempt(String host, int port, String reason) {
        try (SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket(host, port)) {
            socket.setSoTimeout(20_000);
            socket.startHandshake();
            if (reason != null) {
                throw new AssertionError("allocation " + failing + " made a refused peer acceptable");
            }
            socket.getOutputStream().write(SENT);
            byte[] got = socket.getInputStream().readAllBytes();
            if (!Arrays.equals(got, ANSWER)) {
                throw new AssertionError(got.length + " bytes taken for a whole answer");
            }
            return "whole";
        } catch (IOException | OutOfMemoryError failure) {
            last = failure;
            String said = failure.getClass().getName();
            // Any other failure, such as no server, is no refusal of the peer.
            return reason != null && failure instanceof SSLHandshakeException
                    && failure.getMessage().contains(reason) ? "refused" : said;
        }
    }

    static long stop() throws Throwable {
        long made = (long) ALLOCATIONS.invokeExact();
        FAIL_AT.invokeExact(0L, 0);
        failing = 0;
        return made;
    }

    public static void main(String[] args) throws Throwable {
        String host = args[0];
        int port = Integer.parseInt(args[1]);
        int step = Integer.parseInt(args[2]);
        String reason = args.length > 3 ? args[3] : null;
        if (NO_ROOT.equals(reason) && (long) VERSION.invokeExact() < 0x30500000L) {
            System.out.println("from one on: not asked of OpenSSL before 3.5");
            return;
        }
        String normal = attempt(host, port, reason);
        if (!normal.equals(reason == null ? "whole" : "refused")) {
            throw new AssertionError("without a failure: " + normal, last);
        }
        // The first connection set the library up, so this one's count is a connection's own.
        stop();
        attempt(host, port, reason);
        long usual = stop();
        if (usual < 100) {
            throw new AssertionError("only " + usual + " allocations seen, so none may fail");
        }
        for (boolean after : new boolean[] {false, true}) {
            var outcomes = new TreeMap<String, Integer>();
            long tried = 0;
            for (long at = 1;; at += step) {
                failing = at;
                FAIL_AT.invokeExact(at, after ? 1 : 0);
                String outcome = attempt(host, port, reason);
                long made = stop();
                if (made < at) {
                    System.out.println((after ? "from one on: " : "one alone: ") + tried + " tried, " + outcomes);
                    break;
                }
                tried++;
                outcomes.merge(outcome, 1, Integer::sum);
                if (tried % 20 == 0 && !attempt(host, port, reason).equals(normal)) {
                    throw new AssertionError("the connection after allocation " + at + " failed", last);
                }
            }
        }
    }
}
