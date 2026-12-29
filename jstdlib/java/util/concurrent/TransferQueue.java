package java.util.concurrent;

/** A blocking queue whose adders can wait until a taker has received their element. */
public interface TransferQueue<E> extends BlockingQueue<E> {
    /** Hands the element to a taker that waits now, or returns false and leaves the queue as it is. */
    boolean tryTransfer(E e);

    /** Hands the element over, waiting until it has been received. */
    void transfer(E e) throws InterruptedException;

    /** Hands the element over within the time, or takes it back and returns false. */
    boolean tryTransfer(E e, long timeout, TimeUnit unit) throws InterruptedException;

    boolean hasWaitingConsumer();

    int getWaitingConsumerCount();
}
