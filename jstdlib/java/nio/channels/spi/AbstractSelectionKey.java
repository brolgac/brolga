package java.nio.channels.spi;

import java.nio.channels.SelectionKey;
import java.util.Set;

public abstract class AbstractSelectionKey extends SelectionKey {
    private volatile boolean invalid;

    protected AbstractSelectionKey() {}

    public final boolean isValid() { return !invalid; }

    final void invalidate() { invalid = true; }

    public final void cancel() {
        if (invalid) return;
        Set<SelectionKey> retired = ((AbstractSelector) selector()).cancelledKeys();
        synchronized (retired) {
            if (!invalid) {
                retired.add(this);
                invalidate();
                cancelled();
            }
        }
    }

    void cancelled() {}
    void stateChanged() {}
}
