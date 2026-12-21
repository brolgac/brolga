import java.io.InputStream;
import java.text.DateFormat;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Scanner;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.*;
import java.util.logging.*;
import java.io.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ExplanationReplacements {
    static int sum(int[] a, int lo, int hi) {
        if (hi - lo == 1) return a[lo];
        int mid = (lo + hi) / 2;
        return sum(a, lo, mid) + sum(a, mid, hi);
    }

    public static class Messages extends ListResourceBundle {
        protected Object[][] getContents() { return new Object[][] {{"hello", "translated"}}; }
    }

    static final class Pair {
        final String value;
        final int stamp;
        Pair(String value, int stamp) { this.value = value; this.stamp = stamp; }
    }

    static final class Closer implements AutoCloseable {
        public void close() { System.out.println("closed"); }
    }

    // BEGIN replacement: ScopedValues
    static void exampleScopedValues() throws Exception {
        ThreadLocal<String> local = new ThreadLocal<>();
        local.set("scope");
        try { System.out.println(local.get()); } finally { local.remove(); }
    }
    // END replacement: ScopedValues

    // BEGIN replacement: StreamGatherers
    static void exampleStreamGatherers() throws Exception {
        System.out.println(java.util.stream.Stream.of(1, 2, 3).map(n -> n + 1).filter(n -> n > 2).toList());
        List<Integer> items = List.of(1, 2, 3, 4);
        for (int i = 0; i < items.size(); i += 2) System.out.println(items.subList(i, Math.min(i + 2, items.size())));
    }
    // END replacement: StreamGatherers

    // BEGIN replacement: References
    static void exampleReferences() throws Exception {
        LinkedHashMap<String, String> cache = new LinkedHashMap<>() {
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) { return size() > 1; }
        };
        cache.put("a", "1"); cache.put("b", "2"); System.out.println(cache.size());
        try (Closer c = new Closer()) { System.out.println("open"); }
        HashMap<String, String> attached = new HashMap<>();
        attached.put("key", "data"); attached.remove("key"); System.out.println(attached.size());
    }
    // END replacement: References

    // BEGIN replacement: ClassMetadata
    static void exampleClassMetadata() throws Exception {
        Class<?> type = String.class;
        if (type == String.class) System.out.println("known");
    }
    // END replacement: ClassMetadata

    // BEGIN replacement: AtomicFieldUpdaters
    static void exampleAtomicFieldUpdaters() throws Exception {
        AtomicInteger count = new AtomicInteger(); System.out.println(count.incrementAndGet());
        AtomicLong countLong = new AtomicLong(); System.out.println(countLong.incrementAndGet());
    }
    // END replacement: AtomicFieldUpdaters

    // BEGIN replacement: ResourceURLs
    static void exampleResourceURLs() throws Exception {
        try (InputStream resource = ExplanationReplacements.class.getResourceAsStream("/absent")) {
            System.out.println(resource == null);
        }
    }
    // END replacement: ResourceURLs

    // BEGIN replacement: NioChannels
    static void exampleNioChannels() throws Exception {
        ByteBuffer buffer = ByteBuffer.allocate(4);
        buffer.putInt(7);
        System.out.println(buffer.getInt(0));
    }
    // END replacement: NioChannels

    // BEGIN replacement: ScheduledExecutors
    static void exampleScheduledExecutors() throws Exception {
        Thread.sleep(1);
        System.out.println("delayed");
    }
    // END replacement: ScheduledExecutors

    // BEGIN replacement: ForkJoin
    static void exampleForkJoin() throws Exception {
        int[] a = {1, 2, 3, 4};
        System.out.println(sum(a, 0, 2) + sum(a, 2, 4));
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (Future<Integer> answer : pool.invokeAll(List.<Callable<Integer>>of(() -> 2, () -> 3))) {
                System.out.println(answer.get());
            }
        }
    }
    // END replacement: ForkJoin

    // BEGIN replacement: ConcurrencyExtras
    static void exampleConcurrencyExtras() throws Exception {
        CountDownLatch latch = new CountDownLatch(1); latch.countDown(); latch.await();
        System.out.println("latch");
        ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
        lock.readLock().lock();
        try { System.out.println("read"); }
        finally { lock.readLock().unlock(); }
    }
    // END replacement: ConcurrencyExtras

    // BEGIN replacement: CompletionService
    static void exampleCompletionService() throws Exception {
        ExecutorService one = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> answer = one.submit(() -> 7); System.out.println(answer.get());
            CompletableFuture.completedFuture(8).whenComplete((v, e) -> System.out.println(v)).join();
        } finally { one.shutdown(); }
    }
    // END replacement: CompletionService

    // BEGIN replacement: StampedReferences
    static void exampleStampedReferences() throws Exception {
        AtomicReference<Pair> pair = new AtomicReference<>(new Pair("v", 1));
        Pair before = pair.get();
        System.out.println(pair.compareAndSet(before, new Pair("v", 2)));
    }
    // END replacement: StampedReferences

    // BEGIN replacement: LoggingConfiguration
    static void exampleLoggingConfiguration() throws Exception {
        Logger logger = Logger.getLogger("explain");
        logger.setUseParentHandlers(false);
        Handler console = new ConsoleHandler();
        logger.addHandler(console);
        logger.removeHandler(console);
        console.close();
        Path log = Files.createTempFile("explain-log", ".txt");
        try {
            Handler file = new StreamHandler(Files.newOutputStream(log), new SimpleFormatter());
            logger.addHandler(file);
            logger.info("written");
            logger.removeHandler(file);
            file.close();
            System.out.println(Files.readString(log).contains("written"));
        } finally { Files.deleteIfExists(log); }
    }
    // END replacement: LoggingConfiguration

    // BEGIN replacement: StackWalker
    static void exampleStackWalker() throws Exception {
        System.out.println(Thread.currentThread().getStackTrace().length > 0);
    }
    // END replacement: StackWalker

    // BEGIN replacement: TextSegmentation
    static void exampleTextSegmentation() throws Exception {
        String textToSplit = "a,b"; System.out.println(Arrays.toString(textToSplit.split(",")));
    }
    // END replacement: TextSegmentation

    // BEGIN replacement: FileWatching
    static void exampleFileWatching() throws Exception {
        Path watched = Files.createTempFile("watch", ".txt");
        try { System.out.println(Files.getLastModifiedTime(watched).toMillis() > 0); }
        finally { Files.deleteIfExists(watched); }
    }
    // END replacement: FileWatching

    // BEGIN replacement: MethodHandles
    static void exampleMethodHandles() throws Exception {
        String text = "abc"; System.out.println(text.length());
    }
    // END replacement: MethodHandles

    // BEGIN replacement: Preferences
    static void examplePreferences() throws Exception {
        Properties props = new Properties(); props.setProperty("k", "v");
        StringWriter writer = new StringWriter(); props.store(writer, null);
        Properties loaded = new Properties(); loaded.load(new StringReader(writer.toString()));
        System.out.println(loaded.getProperty("k"));
    }
    // END replacement: Preferences

    // BEGIN replacement: CompletableFuture
    static void exampleCompletableFuture() throws Exception {
        System.out.println(CompletableFuture.completedFuture("done").thenApply(String::length).toCompletableFuture().join());
        System.out.println(CompletableFuture.<String>failedFuture(new IllegalArgumentException("bad")).handle((value, error) -> error != null).join());
    }
    // END replacement: CompletableFuture

    // BEGIN replacement: Reflection
    static void exampleReflection() throws Exception {
        String text = "abc"; System.out.println(text.length());
    }
    // END replacement: Reflection

    // BEGIN replacement: Scanner
    static void exampleScanner() throws Exception {
        try (Scanner s = new Scanner("one two")) {
            while (s.hasNext()) System.out.println(s.next());
        }
        try (Scanner s = new Scanner("123 4.5 ff")) {
            System.out.println(new BigInteger(s.next()));
            System.out.println(new BigDecimal(s.next()));
            System.out.println(Integer.parseInt(s.next(), 16));
        }
        try (Scanner s = new Scanner("ab12cd")) {
            Matcher matcher = Pattern.compile("[0-9]+").matcher(s.nextLine());
            System.out.println(matcher.find() ? matcher.group() : "none");
        }
        Path path = Files.createTempFile("explain", ".txt");
        try {
            Files.writeString(path, "from file");
            try (Scanner s = new Scanner(Files.newBufferedReader(path))) {
                System.out.println(s.next());
            }
        } finally { Files.deleteIfExists(path); }
    }
    // END replacement: Scanner

    // BEGIN replacement: Finalization
    static void exampleFinalization() throws Exception {
        try (Closer c = new Closer()) { System.out.println("used"); }
    }
    // END replacement: Finalization

    // BEGIN replacement: ThreadControl
    static void exampleThreadControl() throws Exception {
        Thread worker = new Thread(() -> { while (!Thread.currentThread().isInterrupted()) Thread.yield(); });
        worker.start(); worker.interrupt(); worker.join(); System.out.println("stopped");
        ReentrantLock pauseLock = new ReentrantLock();
        Condition resumed = pauseLock.newCondition();
        AtomicBoolean paused = new AtomicBoolean(true);
        Thread pauser = new Thread(() -> {
            pauseLock.lock();
            try {
                while (paused.get()) resumed.await();
                System.out.println("resumed");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                pauseLock.unlock();
            }
        });
        pauser.start();
        pauseLock.lock();
        try { paused.set(false); resumed.signalAll(); } finally { pauseLock.unlock(); }
        pauser.join();
    }
    // END replacement: ThreadControl

    // BEGIN replacement: ClassLookup
    static void exampleClassLookup() throws Exception {
        Class<?> type = String.class;
        if (type == String.class) System.out.println("known");
    }
    // END replacement: ClassLookup

    // BEGIN replacement: Unsafe
    static void exampleUnsafe() throws Exception {
        AtomicInteger count = new AtomicInteger(); System.out.println(count.incrementAndGet());
    }
    // END replacement: Unsafe

    // BEGIN replacement: JavaSerialization
    static void exampleJavaSerialization() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes); output.writeInt(42); output.close();
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        System.out.println(input.readInt()); input.close();
    }
    // END replacement: JavaSerialization

    // BEGIN replacement: FileAttributes
    static void exampleFileAttributes() throws Exception {
        Path attrs = Files.createTempFile("attrs", ".txt");
        try { System.out.println(Files.getPosixFilePermissions(attrs) != null); }
        finally { Files.deleteIfExists(attrs); }
    }
    // END replacement: FileAttributes

    // BEGIN replacement: Logging
    static void exampleLogging() throws Exception {
        ResourceBundle messages = new Messages();
        Logger translated = Logger.getLogger("translated");
        translated.setUseParentHandlers(false);
        Handler capture = new Handler() {
            public void publish(LogRecord record) { System.out.println(new SimpleFormatter().formatMessage(record)); }
            public void flush() {}
            public void close() {}
        };
        translated.addHandler(capture);
        translated.info(messages.getString("hello"));
        System.getLogger("translated", messages).log(System.Logger.Level.INFO, "hello");
        translated.removeHandler(capture);
    }
    // END replacement: Logging

    // BEGIN replacement: URIAndURL
    static void exampleURIAndURL() throws Exception {
        System.out.println(Path.of("data.bin").getFileName());
    }
    // END replacement: URIAndURL

    // BEGIN replacement: Jar
    static void exampleJar() throws Exception {
        Path extracted = Files.createTempFile("extracted", ".txt");
        try { Files.writeString(extracted, "inside"); System.out.println(Files.readString(extracted)); System.out.println(Files.readAllBytes(extracted).length); }
        finally { Files.deleteIfExists(extracted); }
    }
    // END replacement: Jar

    // BEGIN replacement: JMX
    static void exampleJMX() throws Exception {
        AtomicLong countLong = new AtomicLong(); System.out.println(countLong.incrementAndGet());
    }
    // END replacement: JMX

    // BEGIN replacement: Observable
    interface ChangeListener { void changed(String value); }
    static void exampleObservable() throws Exception {
        ChangeListener listener = value -> System.out.println(value);
        listener.changed("ready");
    }
    // END replacement: Observable

    // BEGIN replacement: LegacyDateTime
    static void exampleLegacyDateTime() throws Exception {
        Date epoch = new Date(0);
        DateFormat usDate = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, Locale.US);
        usDate.setTimeZone(TimeZone.getTimeZone("UTC"));
        System.out.println(usDate.format(epoch));
        DateFormat englishDate = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, Locale.ENGLISH);
        englishDate.setTimeZone(TimeZone.getTimeZone("UTC"));
        System.out.println(englishDate.format(epoch));
        DateFormat rootDate = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, Locale.ROOT);
        rootDate.setTimeZone(TimeZone.getTimeZone("UTC"));
        System.out.println(rootDate.format(epoch));
    }
    // END replacement: LegacyDateTime

    // BEGIN replacement: SecureRandom
    static void exampleSecureRandom() throws Exception {
        try (InputStream in = Files.newInputStream(Path.of("/dev/urandom"))) {
            byte[] key = in.readNBytes(16);
            if (key.length != 16) throw new EOFException("short random read");
            System.out.println(key.length);
        }
    }
    // END replacement: SecureRandom

    public static void main(String[] args) throws Exception {
        exampleScopedValues();
        exampleStreamGatherers();
        exampleReferences();
        exampleClassMetadata();
        exampleAtomicFieldUpdaters();
        exampleResourceURLs();
        exampleNioChannels();
        exampleScheduledExecutors();
        exampleForkJoin();
        exampleConcurrencyExtras();
        exampleCompletionService();
        exampleStampedReferences();
        exampleLoggingConfiguration();
        exampleStackWalker();
        exampleTextSegmentation();
        exampleFileWatching();
        exampleMethodHandles();
        examplePreferences();
        exampleCompletableFuture();
        exampleReflection();
        exampleScanner();
        exampleFinalization();
        exampleThreadControl();
        exampleClassLookup();
        exampleUnsafe();
        exampleJavaSerialization();
        exampleFileAttributes();
        exampleLogging();
        exampleURIAndURL();
        exampleJar();
        exampleJMX();
        exampleObservable();
        exampleLegacyDateTime();
        exampleSecureRandom();
    }
}
