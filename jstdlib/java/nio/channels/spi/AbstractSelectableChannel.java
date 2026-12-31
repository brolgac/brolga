package java.nio.channels.spi;

import java.io.IOException;
import java.nio.channels.SelectableChannel;

public abstract class AbstractSelectableChannel extends SelectableChannel {
    private final SelectorProvider creator;
    private final Object modeLock = new Object();

    protected AbstractSelectableChannel(SelectorProvider provider) {
        creator = provider;
    }

    public final SelectorProvider provider() { return creator; }
    public final boolean isBlocking() { return true; }
    public final Object blockingLock() { return modeLock; }

    protected final void implCloseChannel() throws IOException {
        implCloseSelectableChannel();
    }

    protected abstract void implCloseSelectableChannel() throws IOException;
}
