package java.lang.ref;

/** A reference whose referent the collector may release in response to memory demand. */
public non-sealed class SoftReference<T> extends Reference<T> {
    /** How many collections had run when this was made or last read. Only the runtime uses it. */
    private long used;

    public SoftReference(T referent) {
        super(referent);
    }

    public SoftReference(T referent, ReferenceQueue<? super T> q) {
        super(referent, q);
    }

    @Override
    public T get() {
        return super.get();
    }
}
