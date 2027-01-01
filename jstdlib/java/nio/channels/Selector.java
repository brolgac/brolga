package java.nio.channels;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.spi.SelectorProvider;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

public abstract class Selector implements Closeable {
    protected Selector() {}

    public static Selector open() throws IOException {
        return SelectorProvider.provider().openSelector();
    }

    public abstract SelectorProvider provider();
    public abstract boolean isOpen();
    public abstract Set<SelectionKey> keys();
    public abstract Set<SelectionKey> selectedKeys();
    public abstract int selectNow() throws IOException;
    public abstract int select(long timeout) throws IOException;
    public abstract int select() throws IOException;
    public abstract Selector wakeup();
    public abstract void close() throws IOException;

    public int select(Consumer<SelectionKey> action) throws IOException {
        return select(action, 0);
    }

    public int select(Consumer<SelectionKey> action, long timeout) throws IOException {
        // SelectorDefaults: the timeout, then the action, both before any other call.
        if (timeout < 0) throw new IllegalArgumentException("Negative timeout");
        Objects.requireNonNull(action);
        synchronized (this) {
            var chosen = selectedKeys();
            synchronized (chosen) {
                chosen.clear();
                select(timeout);
                // A copy, so that the action can change the set. Its size counts each key once.
                var keys = new HashSet<>(chosen);
                for (var key : keys) {
                    action.accept(key);
                    if (!isOpen()) throw new ClosedSelectorException();
                }
                return keys.size();
            }
        }
    }

    public int selectNow(Consumer<SelectionKey> action) throws IOException {
        Objects.requireNonNull(action);
        synchronized (this) {
            var chosen = selectedKeys();
            synchronized (chosen) {
                chosen.clear();
                selectNow();
                // A copy, so that the action can change the set. Its size counts each key once.
                var keys = new HashSet<>(chosen);
                for (var key : keys) {
                    action.accept(key);
                    if (!isOpen()) throw new ClosedSelectorException();
                }
                return keys.size();
            }
        }
    }
}
