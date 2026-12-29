package java.util.concurrent;

import java.util.Objects;
import java.util.concurrent.locks.LockSupport;
import brolga.internal.OneThreadWaits;
import brolga.internal.Threads;

/**
 * The elements of a {@link LinkedTransferQueue}, with the threads that wait for theirs to be
 * received. A sender's element is in the queue like any other, and the sender waits for as long
 * as the queue holds the element's number. So whatever takes the element out ends the wait: a
 * taker, {@code remove} or {@code clear}, as by probe. An element that {@code drainTo} gives back
 * under its number still has its sender waiting, if that hasn't run in between.
 */
final class TransferElements<E> extends BlockingElements<E> {
    /** A thread that waits for its element to go; {@code served} while it is not in the line. */
    private static final class Sender<E> extends Waiter<E> {
        final long number;

        Sender(Thread thread, long number) {
            super(thread, null, false);
            this.number = number;
            served = true;
        }
    }

    private final Object queue;
    /** In the order of the senders' numbers, and so in that of their elements. */
    private final Line<E> senders = new Line<>();

    TransferElements(Object queue) {
        super(queue, Integer.MAX_VALUE);
        this.queue = queue;
    }

    /**
     * The queue is never full, so no adder waits; a removal readies the senders it concerns. If
     * only the first elements went, no sender behind one whose element is still there is
     * concerned.
     */
    @Override
    void admit(boolean fromFirst) {
        Waiter<E> waiter = senders.first;
        while (waiter != null) {
            Waiter<E> next = waiter.next;
            if (find(((Sender<E>) waiter).number) < 0) {
                serve(senders, waiter);
            } else if (fromFirst) {
                return;
            }
            waiter = next;
        }
    }

    /**
     * Puts a sender at the end of the line, where a new one belongs. One whose element was given
     * back may find later ones there. These then line up again behind it, first to last.
     */
    private void enter(Sender<E> sender) {
        boolean overtaken = senders.last != null && ((Sender<E>) senders.last).number > sender.number;
        senders.add(sender);
        for (Waiter<E> other = senders.first; overtaken && other != sender;) {
            Waiter<E> next = other.next;
            if (((Sender<E>) other).number > sender.number) {
                senders.remove(other);
                senders.add(other);
            }
            other = next;
        }
    }

    boolean tryTransfer(E e) {
        return handOver(takers, Objects.requireNonNull(e));
    }

    /** False when {@code nanos} pass first, if {@code timed}; the element is then out again. */
    boolean transfer(E e, boolean timed, long nanos) throws InterruptedException {
        Objects.requireNonNull(e);
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        if (handOver(takers, e)) {
            return true;
        }
        if (timed && nanos <= 0) {
            return false;
        }
        if (Threads.cooperative()) {
            return awaitReceipt(new Sender<>(Thread.currentThread(), insertLast(e)), timed, nanos);
        }
        if (!timed) {
            throw OneThreadWaits.deadlock();
        }
        OneThreadWaits.pause(nanos);
        return false;
    }

    private boolean awaitReceipt(Sender<E> sender, boolean timed, long nanos) throws InterruptedException {
        long end = timed ? System.nanoTime() + nanos : 0;
        try {
            while (find(sender.number) >= 0) {
                if (Thread.interrupted()) {
                    throw new InterruptedException();
                }
                long left = timed ? end - System.nanoTime() : 0;
                if (timed && left <= 0) {
                    return false;
                }
                if (sender.served) {
                    sender.served = false;
                    enter(sender);
                }
                if (timed) {
                    LockSupport.parkNanos(queue, left);
                } else {
                    park(queue);
                }
            }
            return true;
        } finally {
            if (!sender.served) {
                senders.remove(sender);
            }
            int position = find(sender.number);
            if (position >= 0) {
                removeAt(position);
            }
        }
    }

    boolean takerWaits() {
        return takers.first != null;
    }

    int waitingTakers() {
        return takers.size();
    }
}
