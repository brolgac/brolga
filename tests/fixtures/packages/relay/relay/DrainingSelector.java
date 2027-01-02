package relay;

import java.io.IOException;
import java.nio.channels.ServerSocketChannel;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * {@link RelaySelector} with a shutdown hook: a stop signal closes the listening socket and lets
 * the connections that are open end, for up to twenty seconds.
 */
public final class DrainingSelector {
    public static void main(String[] args) throws IOException {
        CountDownLatch served = new CountDownLatch(1);
        try (RelaySelector relay =
                new RelaySelector(Settings.of(args), ServerSocketChannel::accept)) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> drain(relay, served)));
            relay.run();
            served.countDown();
        }
    }

    private static void drain(RelaySelector relay, CountDownLatch served) {
        System.out.println("draining");
        relay.stop();
        try {
            System.out.println("drained " + served.await(20, TimeUnit.SECONDS));
        } catch (InterruptedException failed) {
            System.out.println("drain failed " + failed);
        }
    }
}
