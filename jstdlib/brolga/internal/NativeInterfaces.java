package brolga.internal;

/** The machine's network interfaces. */
public final class NativeInterfaces {
    /**
     * The scope id an address of {@code kind} gets from the interface of this name: 1 for
     * link-local, 2 for site-local, 0 for any other. -1 when no interface with an address has the
     * name, -2 when the interface has no address of the kind.
     */
    public static native int scope(byte[] name, int kind);

    /**
     * Reads the interfaces and returns the length of their records, which
     * {@code net/interfaces.rs} describes, or a negated Linux {@code errno}.
     */
    public static native int list();

    /** Copies the records of the last {@link #list} into an array of their length. */
    public static native void copy(byte[] into);

    private NativeInterfaces() {}
}
