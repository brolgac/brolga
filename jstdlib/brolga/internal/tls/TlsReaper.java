package brolga.internal.tls;

import java.lang.ref.PhantomReference;
import java.lang.ref.ReferenceQueue;
import java.util.HashSet;

/** A TLS-only daemon releases native memory after the last reference to its owner disappears. */
final class TlsReaper {
    private static final ReferenceQueue<TlsRecords> queue = new ReferenceQueue<>();
    private static final HashSet<Entry> entries = new HashSet<>();
    private static boolean started;

    private TlsReaper() {}

    static synchronized Entry register(TlsRecords owner, TlsResources resources) {
        Entry entry = new Entry(owner, resources);
        entries.add(entry);
        if (!started) {
            Thread thread = new Thread(TlsReaper::run, "TLS resource cleanup");
            thread.setDaemon(true);
            thread.start();
            started = true;
        }
        return entry;
    }

    private static void run() {
        while (true) {
            try {
                Entry entry = (Entry) queue.remove();
                entry.resources.abandoned();
                forget(entry);
            } catch (InterruptedException ignored) {
                // This daemon has no interrupt-based shutdown contract.
            }
        }
    }

    static synchronized void forget(Entry entry) {
        entries.remove(entry);
        entry.clear();
    }

    static final class Entry extends PhantomReference<TlsRecords> {
        final TlsResources resources;

        Entry(TlsRecords owner, TlsResources resources) {
            super(owner, queue);
            this.resources = resources;
        }
    }
}
