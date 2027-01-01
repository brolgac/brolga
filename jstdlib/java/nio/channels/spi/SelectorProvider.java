package java.nio.channels.spi;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ServiceConfigurationError;

public abstract class SelectorProvider {
    protected SelectorProvider() {
        if (getClass() != Builtin.class) {
            throw new ServiceConfigurationError("Custom SelectorProvider is unsupported (#106)");
        }
    }

    private static final class Builtin extends SelectorProvider {
        public AbstractSelector openSelector() throws IOException {
            return new SocketSelector(this);
        }

        public SocketChannel openSocketChannel() throws IOException {
            return Socket.__jrtOpenChannel(this);
        }

        public ServerSocketChannel openServerSocketChannel() throws IOException {
            return ServerSocket.__jrtOpenChannel(this);
        }
    }

    private static final class Default {
        static final SelectorProvider INSTANCE = create();

        private static SelectorProvider create() {
            String provider = System.getProperty("java.nio.channels.spi.SelectorProvider");
            if (provider != null) {
                throw new ServiceConfigurationError("Custom SelectorProvider is unsupported (#106): " + provider);
            }
            if (brolga.internal.ClassPathProviders.selectorProviderListed()) {
                throw new ServiceConfigurationError("Custom SelectorProvider in META-INF/services is unsupported (#106)");
            }
            return new Builtin();
        }
    }

    public static SelectorProvider provider() { return Default.INSTANCE; }

    public abstract AbstractSelector openSelector() throws IOException;
    public abstract ServerSocketChannel openServerSocketChannel() throws IOException;
    public abstract SocketChannel openSocketChannel() throws IOException;
}
