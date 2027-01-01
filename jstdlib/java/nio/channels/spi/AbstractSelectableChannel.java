package java.nio.channels.spi;

import java.io.IOException;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.SelectableChannel;

public abstract class AbstractSelectableChannel extends SelectableChannel {
    private final SelectorProvider creator;
    private volatile boolean blocking = true;
    private final Object modeLock = new Object();

    protected AbstractSelectableChannel(SelectorProvider provider) {
        creator = provider;
    }

    public final SelectorProvider provider() { return creator; }
    public final boolean isBlocking() { return blocking; }
    public final Object blockingLock() { return modeLock; }

    public final SelectableChannel configureBlocking(boolean block) throws IOException {
        synchronized (modeLock) {
            if (!isOpen()) throw new ClosedChannelException();
            if (block != blocking) {
                implConfigureBlocking(block);
                blocking = block;
            }
            return this;
        }
    }

    protected abstract void implConfigureBlocking(boolean block) throws IOException;

    protected final void implCloseChannel() throws IOException {
        implCloseSelectableChannel();
    }

    protected abstract void implCloseSelectableChannel() throws IOException;
}
