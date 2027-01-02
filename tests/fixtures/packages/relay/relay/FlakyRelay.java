package relay;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * {@link RelayThreads}, as {@link Blocking} {@link Relay} and as {@link Selecting}
 * {@link RelaySelector}, on a listener whose first accepts fail as they do when the process is out
 * of files. It says so if one follows a failure at once.
 */
public final class FlakyRelay {
    /** Fails the first three accepts. */
    private static final class Failures {
        private int count;
        private long failed;

        void beforeAccept() throws SocketException {
            if (count > 0 && count <= 3 && System.nanoTime() - failed < 50_000_000) {
                System.out.println("accepted again without a pause");
            }
            if (count++ < 3) {
                failed = System.nanoTime();
                throw new SocketException("Too many open files");
            }
        }
    }

    private static final class Flaky extends ServerSocket {
        private final Failures failures = new Failures();

        Flaky(int backlog) throws IOException {
            super(0, backlog, InetAddress.getLoopbackAddress());
        }

        @Override
        public Socket accept() throws IOException {
            failures.beforeAccept();
            return super.accept();
        }
    }

    public static void main(String[] args) throws IOException {
        Settings settings = Settings.of(args);
        try (ServerSocket server = new Flaky(settings.backlog());
                ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            Files.writeString(settings.portFile(), server.getLocalPort() + "\n");
            RelayThreads.serve(settings, server, threads);
        }
    }

    public static final class Blocking {
        public static void main(String[] args) throws IOException {
            Settings settings = Settings.of(args);
            try (ServerSocket server = new Flaky(settings.backlog());
                    Connection connection = new Connection(settings)) {
                Files.writeString(settings.portFile(), server.getLocalPort() + "\n");
                Relay.serve(settings, server, connection);
            }
        }
    }

    public static final class Selecting {
        public static void main(String[] args) throws IOException {
            Failures failures = new Failures();
            try (RelaySelector relay = new RelaySelector(Settings.of(args), server -> {
                failures.beforeAccept();
                return server.accept();
            })) {
                relay.run();
            }
        }
    }
}
