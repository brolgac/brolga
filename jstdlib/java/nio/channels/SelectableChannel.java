package java.nio.channels;

import java.nio.channels.spi.AbstractInterruptibleChannel;
import java.nio.channels.spi.SelectorProvider;

public abstract class SelectableChannel extends AbstractInterruptibleChannel implements Channel {
    protected SelectableChannel() {}

    public abstract SelectorProvider provider();
    public abstract int validOps();
    public abstract boolean isBlocking();
    public abstract Object blockingLock();
}
