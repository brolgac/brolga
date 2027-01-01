package brolga.internal.httpserver;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;

/**
 * The server behind a {@link SecureServer}. On each connection it asks the configurator, on the
 * thread a handler would run on, reads what the client sends first and refuses it.
 */
final class SecureCore extends Server {
    private final SecureServer face;
    /** The calls of configure that have not run, of which an executor may hold only so many. */
    private final Semaphore asking = new Semaphore(limits.connections);

    SecureCore(SecureServer face) throws IOException {
        this.face = face;
    }

    @Override
    HttpServer face() {
        return face;
    }

    @Override
    void converse(Connection connection) throws IOException, InterruptedException {
        long end = connection.waitingSince() + headWindow();
        // A probe on the JVM: a client that sends nothing is not asked about.
        connection.await(end);
        Offer offer = ask(connection.remote, end);
        if (offer == null) {
            connection.reset();
            return;
        }
        if (offer.tls13() || offer.tls12()) {
            byte[] answer = new ClientHello(connection, end, offer).answer();
            connection.send(answer, 0, answer.length);
            connection.flush();
        }
        connection.linger(null);
    }

    /** What the configurator leaves on offer, or null when the connection is to be reset. */
    private Offer ask(InetSocketAddress client, long end) throws InterruptedException {
        HttpsConfigurator configurator = face.usable();
        if (configurator == null || !asking.tryAcquire()) {
            return null;
        }
        Question question = new Question(new Parameters(configurator, client));
        if (!submit(question)) {
            if (question.answered.getCount() > 0) {
                asking.release();
            }
            return null;
        }
        return question.answered.await(end - System.nanoTime(), TimeUnit.NANOSECONDS)
                ? question.offer : null;
    }

    /** One call of configure. */
    private final class Question implements Runnable {
        private final Parameters parameters;
        private final CountDownLatch answered = new CountDownLatch(1);
        private Offer offer;

        private Question(Parameters parameters) {
            this.parameters = parameters;
        }

        @Override
        public void run() {
            try {
                parameters.getHttpsConfigurator().configure(parameters);
                offer = parameters.offer();
            } catch (Exception failed) {
                // No offer, so the connection resets.
            } catch (Throwable thrown) {
                if (getExecutor() != null) {
                    throw thrown;
                }
            } finally {
                asking.release();
                answered.countDown();
            }
        }
    }
}
