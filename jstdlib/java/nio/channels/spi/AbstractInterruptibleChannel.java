package java.nio.channels.spi;

import brolga.internal.Scheduler;
import java.io.IOException;
import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.Channel;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.InterruptibleChannel;

public abstract class AbstractInterruptibleChannel implements Channel, InterruptibleChannel {
    private final Object closing = new Object();
    private volatile boolean closed;
    private boolean interrupted;
    private long victim;

    protected AbstractInterruptibleChannel() {}

    public final boolean isOpen() { return !closed; }

    public final void close() throws IOException {
        synchronized (closing) {
            if (!closed) {
                closed = true;
                implCloseChannel();
            }
        }
    }

    protected abstract void implCloseChannel() throws IOException;

    // Each active operation has its own registration. No task switch occurs while editing the list.
    private static final class Operation {
        final long task = Scheduler.current();
        final AbstractInterruptibleChannel channel;
        final AbstractSelector selector;
        Operation next;

        Operation(AbstractInterruptibleChannel channel, AbstractSelector selector) {
            this.selector = selector;
            this.channel = channel;
        }
    }

    private static Operation active;

    private static Operation take(long task) {
        Operation previous = null;
        for (Operation op = active; op != null; op = op.next) {
            if (op.task == task) {
                if (previous == null) active = op.next;
                else previous.next = op.next;
                op.next = null;
                return op;
            }
            previous = op;
        }
        return null;
    }

    protected final void begin() {
        install(new Operation(this, null));
    }

    static void selecting(AbstractSelector selector) {
        install(new Operation(null, selector));
    }

    static void endSelection() {
        take(Scheduler.current());
    }

    private static void install(Operation op) {
        op.next = active;
        active = op;
        if (Scheduler.isInterrupted(op.task)) {
            __jrtInterrupt(op.task);
        }
    }

    public static void __jrtInterrupt(long task) {
        Operation op = take(task);
        if (op == null) return;
        if (op.selector != null) op.selector.wakeup();
        else op.channel.interrupt(task);
    }

    private void interrupt(long task) {
        synchronized (closing) {
            if (closed) return;
            interrupted = true;
            victim = task;
            try {
                close();
            } catch (IOException ignored) {
                // The blocked operation reports the interrupt even if releasing the resource failed.
            }
        }
    }

    protected final void end(boolean completed) throws AsynchronousCloseException {
        long task = Scheduler.current();
        if (interrupted && victim == task) {
            interrupted = false;
            throw new ClosedByInterruptException();
        }
        take(task);
        if (!completed && closed) throw new AsynchronousCloseException();
    }
}
