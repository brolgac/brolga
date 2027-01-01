package java.nio.channels;

public abstract class SelectionKey {
    public static final int OP_READ = 1;
    public static final int OP_WRITE = 4;
    public static final int OP_CONNECT = 8;
    public static final int OP_ACCEPT = 16;

    private volatile Object value;
    private final Object exchange = new Object();

    protected SelectionKey() {}

    public abstract SelectableChannel channel();
    public abstract Selector selector();
    public abstract boolean isValid();
    public abstract void cancel();
    public abstract int interestOps();
    public abstract SelectionKey interestOps(int ops);
    public abstract int readyOps();

    public int interestOpsOr(int ops) {
        synchronized (this) {
            int current = interestOps();
            interestOps(ops | current);
            return current;
        }
    }

    public int interestOpsAnd(int ops) {
        synchronized (this) {
            int current = interestOps();
            interestOps(ops & current);
            return current;
        }
    }

    public final boolean isReadable() { return (OP_READ & readyOps()) != 0; }
    public final boolean isWritable() { return (OP_WRITE & readyOps()) != 0; }
    public final boolean isConnectable() { return (OP_CONNECT & readyOps()) != 0; }
    public final boolean isAcceptable() { return (OP_ACCEPT & readyOps()) != 0; }

    public final Object attachment() { return value; }

    public final Object attach(Object ob) {
        synchronized (exchange) {
            Object last = value;
            value = ob;
            return last;
        }
    }
}
