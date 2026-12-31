package brolga.internal;

import java.lang.ref.WeakReference;

/** The raw and wrapped engines last released by end(). A collection may take either. */
final class EngineCache<T> {
    private WeakReference<T> raw;
    private WeakReference<T> wrapped;

    synchronized T take(boolean nowrap) {
        WeakReference<T> slot = nowrap ? raw : wrapped;
        if (nowrap) raw = null; else wrapped = null;
        return slot == null ? null : slot.get();
    }

    synchronized void put(boolean nowrap, WeakReference<T> idle) {
        if (nowrap) raw = idle; else wrapped = idle;
    }

    private static native void turn();

    static void giveTurn() { if (Threads.cooperative()) turn(); }

    // Both engines use the compressor's eight-millisecond budget, with no native call active.
    static long deadline() {
        return Threads.cooperative() ? System.nanoTime() + 8000000 : 0;
    }

    static long giveTurn(long deadline) {
        if (Threads.cooperative()) {
            turn();
            if (System.nanoTime() >= deadline) {
                Thread.yield();
                return deadline();
            }
        }
        return deadline;
    }
}
