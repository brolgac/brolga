package java.nio.channels.spi;

import java.io.IOException;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.util.HashSet;
import java.util.Set;

public abstract class AbstractSelector extends Selector {
    private final Set<SelectionKey> retired = new HashSet<>();
    private final SelectorProvider creator;
    private volatile boolean open = true;

    protected AbstractSelector(SelectorProvider provider) {
        creator = provider;
    }

    public final SelectorProvider provider() { return creator; }
    public final boolean isOpen() { return open; }

    public final void close() throws IOException {
        synchronized (retired) {
            if (!open) return;
            open = false;
        }
        implCloseSelector();
    }

    protected abstract void implCloseSelector() throws IOException;
    protected abstract SelectionKey register(AbstractSelectableChannel ch, int ops, Object att);

    protected final Set<SelectionKey> cancelledKeys() { return retired; }

    protected final void deregister(AbstractSelectionKey key) {
        ((AbstractSelectableChannel) key.channel()).unlink(key);
        key.invalidate();
    }

    protected final void begin() {
        AbstractInterruptibleChannel.selecting(this);
    }

    protected final void end() {
        AbstractInterruptibleChannel.endSelection();
    }
}
