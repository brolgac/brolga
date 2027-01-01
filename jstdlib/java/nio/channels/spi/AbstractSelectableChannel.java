package java.nio.channels.spi;

import java.io.IOException;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.ClosedSelectorException;
import java.nio.channels.IllegalBlockingModeException;
import java.nio.channels.IllegalSelectorException;
import java.nio.channels.SelectableChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.util.Arrays;

public abstract class AbstractSelectableChannel extends SelectableChannel {
    private static final SelectionKey[] NONE = {};

    // What a channel gets with its first registration. register holds this monitor while it looks up
    // or adds a key; keyFor, isRegistered and close wait for it. An array is never changed in place,
    // so a reader without the monitor sees a whole one.
    private static final class Registrations {
        volatile SelectionKey[] keys = NONE;
    }

    private final SelectorProvider creator;
    private volatile boolean blocking = true;
    private final Object modeLock = new Object();
    private volatile Registrations registrations;

    protected AbstractSelectableChannel(SelectorProvider provider) {
        creator = provider;
    }

    public final SelectorProvider provider() { return creator; }
    public final boolean isBlocking() { return blocking; }
    public final Object blockingLock() { return modeLock; }

    public final boolean isRegistered() {
        var registered = registrations;
        if (registered == null) return false;
        synchronized (registered) {
            return registered.keys.length != 0;
        }
    }

    public final SelectionKey keyFor(Selector sel) {
        var registered = registrations;
        if (registered == null) return null;
        synchronized (registered) {
            for (var key : registered.keys) {
                // SelectorRegister: a program's selector can have returned null as a key.
                if (key != null && key.selector() == sel) return key;
            }
            return null;
        }
    }

    public final SelectionKey register(Selector sel, int ops, Object att) throws ClosedChannelException {
        // SelectorRegister: the ops, then open, then the blocking mode. The first two never wait.
        if ((ops & ~validOps()) != 0) throw new IllegalArgumentException();
        if (!isOpen()) throw new ClosedChannelException();
        SelectionKey key;
        synchronized (modeLock) {
            // close() does not take modeLock, so it can have run during the wait.
            if (!isOpen()) throw new ClosedChannelException();
            if (blocking) throw new IllegalBlockingModeException();
            if (registrations == null) registrations = new Registrations();
            var registered = registrations;
            synchronized (registered) {
                key = keyFor(sel);
                if (key != null) {
                    // SelectorRegister: a cancelled key takes the attachment, null too, before it throws.
                    key.attach(att);
                    key.interestOps(ops);
                } else {
                    // Whether the selector is open or suits this channel is its own register's check.
                    key = ((AbstractSelector) sel).register(this, ops, att);
                    // Read the array only now: the selector can have unlinked a key meanwhile.
                    var keys = Arrays.copyOf(registered.keys, registered.keys.length + 1);
                    keys[keys.length - 1] = key;
                    registered.keys = keys;
                }
            }
        }
        // A channel closed meanwhile gives a cancelled key, also when close() has not reached it:
        // the selector's own register closed it, or close() still waits for the monitor.
        if (key != null && !isOpen()) key.cancel();
        return key;
    }

    // A selector calls this under its cancelledKeys(), which register can wait for while it holds
    // the monitor, so this must not wait for it. No task switches between reading and replacing.
    final void unlink(AbstractSelectionKey removed) {
        var registered = registrations;
        if (registered == null) return;
        var keys = registered.keys;
        int count = 0;
        for (var key : keys) {
            if (key != removed) count++;
        }
        if (count == keys.length) return;
        var rest = count == 0 ? NONE : new SelectionKey[count];
        int next = 0;
        for (var key : keys) {
            // SelectorRegister: every place that holds the key goes at once.
            if (key != removed) rest[next++] = key;
        }
        registered.keys = rest;
    }

    protected long __jrtSocket() { return -1; }

    protected final void __jrtStateChanged() {
        var registered = registrations;
        if (registered == null) return;
        for (var key : registered.keys) {
            if (key instanceof AbstractSelectionKey own && own.isValid()) own.stateChanged();
        }
    }

    public final SelectableChannel configureBlocking(boolean block) throws IOException {
        synchronized (modeLock) {
            if (!isOpen()) throw new ClosedChannelException();
            if (block && isRegistered()) throw new IllegalBlockingModeException();
            if (block != blocking) {
                implConfigureBlocking(block);
                blocking = block;
            }
            return this;
        }
    }

    protected abstract void implConfigureBlocking(boolean block) throws IOException;

    protected final void implCloseChannel() throws IOException {
        try {
            implCloseSelectableChannel();
        } finally {
            var registered = registrations;
            if (registered != null) {
                SelectionKey[] keys;
                // Waits for a register in progress. The array stays whole while cancel() waits.
                synchronized (registered) {
                    keys = registered.keys;
                }
                for (var key : keys) {
                    if (key != null) key.cancel();
                }
            }
        }
    }

    protected abstract void implCloseSelectableChannel() throws IOException;
}
