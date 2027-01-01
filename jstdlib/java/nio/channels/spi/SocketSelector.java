package java.nio.channels.spi;

import brolga.internal.NativeFiles;
import brolga.internal.NativeSockets;
import java.io.IOException;
import java.lang.ref.Cleaner;
import java.nio.channels.CancelledKeyException;
import java.nio.channels.ClosedSelectorException;
import java.nio.channels.IllegalSelectorException;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;

final class SocketSelector extends AbstractSelector {
    private static final Cleaner CLEANER = Cleaner.create();
    private final long token;
    private final Cleaner.Cleanable cleanup;
    private final Map<Long, Registration> sockets = new HashMap<>();
    private final Set<SelectionKey> view = Collections.unmodifiableSet(new Membership());
    private final Set<SelectionKey> chosen = new HashSet<>();
    private final Set<SelectionKey> selected = new Selected();
    private Registration pendingChanges;
    private final Object idle = new Object();
    private boolean waiting;
    private boolean selecting;
    private long[] results = new long[0];

    SocketSelector(SelectorProvider provider) throws IOException {
        super(provider);
        long id = NativeSockets.selector();
        if (id < 0) throw new IOException(NativeFiles.message((int) -id));
        token = id;
        cleanup = CLEANER.register(this, () -> NativeSockets.releaseSelector(id));
    }

    private void checkOpen() {
        if (!isOpen()) throw new ClosedSelectorException();
    }

    public Set<SelectionKey> keys() {
        checkOpen();
        return view;
    }

    public Set<SelectionKey> selectedKeys() {
        checkOpen();
        return selected;
    }

    private final class Membership extends AbstractSet<SelectionKey> {
        public int size() {
            synchronized (cancelledKeys()) { return sockets.size(); }
        }

        public boolean contains(Object key) {
            synchronized (cancelledKeys()) {
                return key instanceof Registration k && sockets.get(k.handle) == k;
            }
        }

        public Iterator<SelectionKey> iterator() {
            synchronized (cancelledKeys()) {
                return new ArrayList<SelectionKey>(sockets.values()).iterator();
            }
        }

        public Spliterator<SelectionKey> spliterator() {
            return Spliterators.spliteratorUnknownSize(iterator(),
                    Spliterator.CONCURRENT | Spliterator.DISTINCT | Spliterator.NONNULL);
        }
    }

    private final class Selected extends AbstractSet<SelectionKey> {
        public int size() { return chosen.size(); }
        public Iterator<SelectionKey> iterator() { return chosen.iterator(); }
        public boolean contains(Object key) { return chosen.contains(key); }
        public boolean remove(Object key) { return chosen.remove(key); }
        public void clear() { chosen.clear(); }
        public boolean add(SelectionKey key) { throw new UnsupportedOperationException(); }
        public boolean addAll(Collection<? extends SelectionKey> keys) {
            throw new UnsupportedOperationException();
        }
    }

    protected SelectionKey register(AbstractSelectableChannel channel, int ops, Object attachment) {
        long handle = channel.__jrtSocket();
        // SelectorRegister: a channel of another kind is refused even by a closed selector.
        if (handle < 0) throw new IllegalSelectorException();
        synchronized (cancelledKeys()) {
            checkOpen();
            Registration key = new Registration(channel, handle, ops);
            key.attach(attachment);
            sockets.put(handle, key);
            key.queue();
            return key;
        }
    }

    private final class Registration extends AbstractSelectionKey {
        final AbstractSelectableChannel source;
        final long handle;
        private volatile int interest;
        private int active;
        private volatile int ready;
        private Registration nextChange;
        private Registration previousChange;

        private void queue() {
            if (previousChange == null && pendingChanges != this) {
                nextChange = pendingChanges;
                if (nextChange != null) nextChange.previousChange = this;
                pendingChanges = this;
            }
        }

        private void dequeue() {
            if (previousChange != null) previousChange.nextChange = nextChange;
            if (pendingChanges == this) pendingChanges = nextChange;
            if (nextChange != null) nextChange.previousChange = previousChange;
            nextChange = previousChange = null;
        }

        Registration(AbstractSelectableChannel channel, long handle, int ops) {
            source = channel;
            this.handle = handle;
            interest = ops;
        }

        public java.nio.channels.SelectableChannel channel() { return source; }
        public Selector selector() { return SocketSelector.this; }

        private void checkValid() {
            if (!isValid()) throw new CancelledKeyException();
        }

        public int interestOps() {
            checkValid();
            return interest;
        }

        public SelectionKey interestOps(int ops) {
            synchronized (cancelledKeys()) {
                checkValid();
                if ((ops & ~source.validOps()) != 0) throw new IllegalArgumentException();
                if (ops != interest) {
                    interest = ops;
                    queue();
                }
                return this;
            }
        }

        public int readyOps() {
            checkValid();
            return ready;
        }

        private int apply(int ops) {
            boolean pending = source instanceof SocketChannel client && client.isConnectionPending();
            return NativeSockets.interest(token, handle, pending ? -ops : ops);
        }

        void cancelled() {
            dequeue();
            if (active != 0) apply(0);
            active = 0;
        }

        void stateChanged() {
            // The watch already exists. Only the meaning of a writable descriptor changes.
            if (active != 0) apply(active);
        }

        boolean record(int mask) {
            if (chosen.add(this)) {
                ready = mask;
                return true;
            }
            int previous = ready;
            ready |= mask;
            return previous != ready;
        }
    }

    private void purge() {
        synchronized (cancelledKeys()) {
            if (cancelledKeys().isEmpty()) return;
            for (SelectionKey entry : cancelledKeys()) {
                Registration key = (Registration) entry;
                sockets.remove(key.handle);
                chosen.remove(key);
                deregister(key);
            }
            cancelledKeys().clear();
        }
    }

    private void prepare() throws IOException {
        synchronized (cancelledKeys()) {
            purge();
            while (pendingChanges != null) {
                Registration key = pendingChanges;
                if (key.isValid()) {
                    int status = key.apply(key.interest);
                    if (status < 0) throw new IOException(NativeFiles.message(-status));
                    key.active = key.interest;
                }
                key.dequeue();
            }
            if (results.length / 2 < sockets.size()) results = new long[4 * sockets.size()];
        }
    }

    public Selector wakeup() {
        synchronized (idle) {
            NativeSockets.wakeup(token);
            if (waiting) idle.notifyAll();
        }
        return this;
    }

    protected void implCloseSelector() {
        wakeup();
        synchronized (this) {
            synchronized (selected) {
                synchronized (cancelledKeys()) {
                    for (Registration key : sockets.values()) {
                        key.dequeue();
                        deregister(key);
                    }
                    sockets.clear();
                    chosen.clear();
                    pendingChanges = null;
                    cancelledKeys().clear();
                    cleanup.clean();
                }
            }
        }
    }

    private int query(long millis) throws IOException {
        try {
            if (millis >= 0) begin();
            int count = NativeSockets.query(token, results, millis);
            if (count == NativeSockets.TIMED_OUT) {
                // No external source. Check the wake credit again under the private gate.
                synchronized (idle) {
                    waiting = true;
                    try {
                        while (NativeSockets.query(token, results, 0) == NativeSockets.TIMED_OUT) {
                            idle.wait();
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        NativeSockets.query(token, results, -1);
                    } finally {
                        waiting = false;
                    }
                }
                return 0;
            }
            if (count < 0) throw new IOException(NativeFiles.message(-count));
            return count;
        } finally {
            if (millis >= 0) end();
        }
    }

    private synchronized int round(long millis, Consumer<SelectionKey> action) throws IOException {
        checkOpen();
        if (selecting) throw new IllegalStateException();
        synchronized (selected) {
            selecting = true;
            try {
                prepare();
                int count = query(millis);
                int delivered = 0;
                for (int i = 0; i < count; i++) {
                    Registration key = sockets.get(results[2 * i]);
                    if (!key.isValid()) continue;
                    int mask = (int) results[2 * i + 1];
                    if (action == null) {
                        if (key.record(mask)) delivered++;
                    } else {
                        key.ready = mask;
                        action.accept(key);
                        checkOpen();
                        delivered++;
                    }
                }
                return delivered;
            } finally {
                selecting = false;
                purge();
            }
        }
    }

    public int select() throws IOException { return round(0, null); }
    public int selectNow() throws IOException { return round(-1, null); }

    public int select(long timeout) throws IOException {
        if (timeout < 0) throw new IllegalArgumentException("Negative timeout");
        return round(timeout, null);
    }

    public int selectNow(Consumer<SelectionKey> action) throws IOException {
        return round(-1, Objects.requireNonNull(action));
    }

    public int select(Consumer<SelectionKey> action, long timeout) throws IOException {
        Objects.requireNonNull(action);
        if (timeout < 0) throw new IllegalArgumentException("Negative timeout");
        return round(timeout, action);
    }
}
