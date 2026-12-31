import java.io.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.*;

/** Callbacks can wait for a caller's lock while another stream operation runs. */
public class DeflaterCallbacks {
    interface Action { void run() throws Exception; }
    static final Object gate = new Object();
    static final class Pause {
        final CountDownLatch entered = new CountDownLatch(1);
        final AtomicBoolean armed = new AtomicBoolean(true);
        void visit() {
            if (armed.getAndSet(false)) {
                entered.countDown();
                synchronized (gate) { }
            }
        }
    }
    static void exercise(Pause pause, Action worker, Action action, boolean closingRace) throws Exception {
        Throwable[] failure = new Throwable[1];
        Thread thread;
        synchronized (gate) {
            thread = Thread.ofVirtual().start(() -> {
                try { worker.run(); }
                catch (IllegalStateException | NullPointerException | IOException expectedAfterClose) {
                    if (!closingRace) failure[0] = expectedAfterClose;
                }
                catch (Throwable t) { failure[0] = t; }
            });
            pause.entered.await();
            action.run();
        }
        thread.join();
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }
    public static void main(String[] args) throws Exception {
        // finish calls the sink without owning the public stream monitor.
        Pause gzipPause = new Pause();
        OutputStream gzipSink = new OutputStream() {
            int calls;
            public void write(int b) { }
            public void write(byte[] b, int off, int len) {
                if (++calls == 2) gzipPause.visit();
            }
        };
        GZIPOutputStream gzip = new GZIPOutputStream(gzipSink);
        gzip.write(7);
        exercise(gzipPause, gzip::finish, () -> {
            try { gzip.write(9); throw new AssertionError("write after finish"); }
            catch (IOException expected) { }
        }, false);
        gzip.close();
        System.out.println("gzip finish callback");
        for (int kind = 0; kind < 3; kind++) for (int op = 0; op < 4; op++) {
            Pause pause = new Pause();
            final int callback = kind;
            OutputStream sink = new OutputStream() {
                public void write(int b) { if (callback == 1) pause.visit(); }
                public void write(byte[] b, int off, int len) { if (callback == 1) pause.visit(); }
                public void flush() { if (callback == 0) pause.visit(); }
            };
            Deflater engine = kind == 2 ? new Deflater() {
                @Override public int deflate(byte[] out, int off, int len) {
                    pause.visit(); return super.deflate(out, off, len);
                }
            } : new Deflater();
            DeflaterOutputStream stream = new DeflaterOutputStream(sink, engine);
            int operation = op;
            exercise(pause, () -> {
                if (callback == 0) stream.flush();
                else stream.write(new byte[10000]);
            }, () -> {
                switch (operation) {
                    case 0 -> stream.finish();
                    case 1 -> stream.flush();
                    case 2 -> stream.close();
                    case 3 -> stream.write(new byte[] {1, 2, 3});
                    default -> throw new AssertionError();
                }
            }, false);
            engine.end();
            System.out.println("callback " + kind + " operation " + op);
        }
        for (int op = 0; op < 3; op++) {
            Pause pause = new Pause();
            Deflater engine = new Deflater();
            InputStream source = new ByteArrayInputStream(new byte[100]) {
                @Override public synchronized int read(byte[] b, int off, int len) {
                    pause.visit(); return super.read(b, off, len);
                }
            };
            DeflaterInputStream stream = new DeflaterInputStream(source, engine);
            int operation = op;
            exercise(pause, () -> stream.read(new byte[1000]), () -> {
                if (operation == 0) stream.close();
                else if (operation == 1) engine.finish();
                else stream.available();
            }, op == 0);
            engine.end();
            System.out.println("source operation " + op);
        }
    }
}
