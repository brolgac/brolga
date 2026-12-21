import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Scanner;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.ErrorManager;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.SimpleFormatter;

public class Rewrite464Callbacks {
    static final class Sequence implements CharSequence {
        Reader reader;
        boolean first = true;
        int action;
        public int length() { return 6; }
        public CharSequence subSequence(int start, int end) { return "abcdef".subSequence(start, end); }
        public char charAt(int index) {
            if (first && (action != 2 || index == 5)) {
                first = false;
                if (action == 0) {
                    try { System.out.println("nested=" + reader.read()); } catch (IOException e) { throw new AssertionError(e); }
                } else if (action == 1) {
                    throw new IllegalArgumentException("callback");
                } else {
                    try { System.out.println("skip=" + reader.skip(6)); } catch (IOException e) { throw new AssertionError(e); }
                }
            }
            return "abcdef".charAt(index);
        }
    }

    static final class LengthSequence implements CharSequence {
        Reader reader;
        boolean afterCharacter;
        final boolean reenter;
        LengthSequence(boolean reenter) { this.reenter = reenter; }
        public int length() {
            if (afterCharacter) {
                afterCharacter = false;
                if (!reenter) throw new IllegalStateException("length after charAt");
                try { reader.skip(2); } catch (IOException e) { throw new AssertionError(e); }
            }
            return 6;
        }
        public char charAt(int index) { afterCharacter = true; return "abcdef".charAt(index); }
        public CharSequence subSequence(int start, int end) { return "abcdef".subSequence(start, end); }
    }

    static final class ComparedSource implements InstantSource {
        int comparisons;
        public Instant instant() { return Instant.EPOCH; }
        public boolean equals(Object other) { comparisons++; return this == other; }
    }

    static final class LoggingHandler extends Handler {
        public void publish(LogRecord record) { reportError("failure", null, ErrorManager.GENERIC_FAILURE); }
        public void flush() { }
        public void close() { }
        public ErrorManager getErrorManager() { System.out.println("getter"); return new ErrorManager(); }
    }

    static final class InterruptFuture implements Future<String> {
        int calls;
        public boolean cancel(boolean interrupt) { return false; }
        public boolean isCancelled() { return false; }
        public boolean isDone() { return true; }
        public String get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException { return get(); }
        public String get() throws InterruptedException, ExecutionException {
            if (++calls < 3) { Thread.interrupted(); throw new InterruptedException(); }
            throw new ExecutionException(new Exception("fault")) {
                public Throwable getCause() {
                    return super.getCause();
                }
            };
        }
    }

    static void readerCases() throws Exception {
        for (int action = 0; action < 3; action++) {
            Sequence sequence = new Sequence();
            sequence.action = action;
            sequence.reader = Reader.of(sequence);
            char[] buffer = new char[6];
            try { System.out.println("bulk=" + sequence.reader.read(buffer) + ":" + new String(buffer)); }
            catch (IllegalArgumentException e) { System.out.println("bulk-threw=" + e.getMessage()); }
            System.out.println("next=" + sequence.reader.read() + ":" + sequence.reader.read());
        }
        for (boolean reenter : new boolean[] {false, true}) {
            LengthSequence sequence = new LengthSequence(reenter);
            sequence.reader = Reader.of(sequence);
            try { System.out.println("length-bulk=" + sequence.reader.read(new char[2])); }
            catch (IllegalStateException e) { System.out.println("length-threw=" + e.getMessage()); }
            sequence.afterCharacter = false;
            System.out.println("length-next=" + sequence.reader.read());
        }
        Reader closed = Reader.of("abc");
        closed.close();
        try { closed.read((char[]) null, 1, 1); } catch (Exception e) { System.out.println("closed=" + e.getClass().getSimpleName()); }
    }

    public static void main(String[] args) throws Exception {
        readerCases();
        LoggingHandler handler = new LoggingHandler();
        handler.setErrorManager(new ErrorManager() { public void error(String message, Exception ex, int code) { System.out.println("installed"); } });
        handler.publish(null);
        Handler failing = new Handler() {
            public void publish(LogRecord record) { reportError("failure", null, ErrorManager.GENERIC_FAILURE); }
            public void flush() { }
            public void close() { }
        };
        failing.setErrorManager(new ErrorManager() { public void error(String message, Exception ex, int code) {
            throw new RuntimeException() {
                public void printStackTrace() { System.err.println("direct-stack"); }
                public void printStackTrace(PrintWriter out) { System.err.println("writer-stack"); }
            };
        } });
        failing.publish(null);
        Thread.currentThread().interrupt();
        System.out.println("future=" + new InterruptFuture().exceptionNow().getMessage() + ":" + Thread.interrupted());
        Runnable task = new Runnable() { public void run() { } public String toString() { return "task-marker"; } };
        Callable<String> callable = Executors.callable(task, "value");
        System.out.println("callable=" + callable.toString().contains("task-marker") + ":" + callable.call());
        Path root = Files.createTempDirectory("rewrite464");
        Path real = Files.createDirectory(root.resolve("real"));
        Path link = Files.createSymbolicLink(root.resolve("link"), real.getFileName());
        System.out.println("link=" + (Files.createDirectories(link) == link));
        Path file = Files.createFile(root.resolve("file"));
        Path dangling = Files.createSymbolicLink(root.resolve("dangling"), Path.of("missing"));
        Path loop = Files.createSymbolicLink(root.resolve("loop"), Path.of("loop"));
        for (Path path : new Path[] {file.resolve("a/b/c"), dangling.resolve("a/b"), loop.resolve("a/b")}) {
            try { Files.createDirectories(path); System.out.println("directory=ok"); }
            catch (java.nio.file.FileSystemException e) {
                System.out.println("directory=" + e.getClass().getSimpleName() + ":"
                        + root.relativize(Path.of(e.getFile())));
            }
        }
        Files.delete(loop); Files.delete(dangling); Files.delete(file);
        Files.delete(link); Files.delete(real); Files.delete(root);
        PrintWriter[] trace = new PrintWriter[1];
        LogRecord record = new LogRecord(Level.WARNING, "message");
        record.setThrown(new RuntimeException("trace") { public void printStackTrace(PrintWriter writer) { trace[0] = writer; } });
        new SimpleFormatter().format(record);
        trace[0].write("after-close");
        System.out.println("trace-closed=" + trace[0].checkError());
        Scanner scanner = new Scanner("aba").useDelimiter("\\G");
        int tokens = 0;
        while (scanner.hasNext() && tokens < 8) { scanner.next(); tokens++; }
        System.out.println("scanner-tokens=" + tokens);
        InstantSource source = new InstantSource() {
            public Instant instant() { return Instant.EPOCH; }
            public java.time.Clock withZone(ZoneId zone) { System.out.println("zone=" + zone); return java.time.Clock.fixed(Instant.EPOCH, ZoneOffset.UTC); }
        };
        ComparedSource compared = new ComparedSource();
        java.time.Clock utc = compared.withZone(ZoneOffset.UTC);
        System.out.println("zone-compare=" + utc.equals(compared.withZone(ZoneOffset.ofHours(1)))
                + ":" + compared.comparisons);
        try { System.out.println("null-zones=" + compared.withZone(null).equals(new ComparedSource().withZone(null))); }
        catch (NullPointerException e) { System.out.println("null-zones=NPE"); }
        try { InstantSource.tick(source, null); } catch (NullPointerException e) { System.out.println("tick-null"); }
        try { InstantSource.offset(source, null); } catch (NullPointerException e) { System.out.println("offset-null"); }
    }
}
