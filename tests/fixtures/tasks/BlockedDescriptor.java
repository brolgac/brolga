import java.io.BufferedReader;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/**
 * One thread waits on a descriptor while another ticks. The test reads the ticks from standard
 * error and only then gives the waiting call what it waits for, so a tick after "waiting" shows
 * that the others run.
 */
public class BlockedDescriptor {
    private static volatile boolean done;

    private static void ticker() {
        Thread ticker = new Thread(() -> {
            while (!done) {
                System.err.println("tick");
                try {
                    Thread.sleep(5);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        ticker.setDaemon(true);
        ticker.start();
    }

    private static void say(String text) {
        System.err.println(text);
    }

    private static String describe(byte[] bytes, int n) {
        return n < 0 ? "end" : new String(bytes, 0, n, StandardCharsets.UTF_8);
    }

    private static byte[] letters(int length) {
        byte[] bytes = new byte[length];
        Arrays.fill(bytes, (byte) 'x');
        return bytes;
    }

    public static void main(String[] args) throws Exception {
        String mode = args[0];
        String path = args.length > 1 ? args[1] : null;
        byte[] bytes = new byte[64];
        ticker();
        say("waiting");
        switch (mode) {
            case "stdin" -> {
                for (int n = 0; n >= 0; ) {
                    n = System.in.read(bytes);
                    say("read " + describe(bytes, n));
                }
            }
            case "stdin-lines" -> {
                BufferedReader reader = new BufferedReader(
                        new java.io.InputStreamReader(System.in, StandardCharsets.UTF_8));
                for (String line; (line = reader.readLine()) != null; ) {
                    say("read " + line);
                }
            }
            case "stdin-error" -> {
                try {
                    say("read " + describe(bytes, System.in.read(bytes)));
                } catch (IOException e) {
                    say("threw " + e.getClass().getName() + " " + e.getMessage());
                }
            }
            case "fis" -> {
                try (FileInputStream in = new FileInputStream(path)) {
                    say("opened");
                    say("read " + describe(bytes, in.read(bytes)));
                }
            }
            case "raf" -> {
                try (RandomAccessFile in = new RandomAccessFile(path, "r")) {
                    say("opened");
                    say("read " + describe(bytes, in.read(bytes)));
                }
            }
            case "files" -> {
                try (InputStream in = Files.newInputStream(Path.of(path))) {
                    say("opened");
                    say("read " + describe(bytes, in.read(bytes)));
                }
            }
            case "reader" -> {
                try (BufferedReader in = Files.newBufferedReader(Path.of(path))) {
                    say("opened");
                    say("read " + in.readLine());
                }
            }
            case "copy" -> {
                Path target = Path.of(path + ".copy");
                try (InputStream in = new FileInputStream(path)) {
                    say("copied " + Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING));
                }
                say("holds " + Files.readString(target));
                Files.delete(target);
            }
            case "stdout" -> {
                System.out.write(letters(1 << 20));
                System.out.flush();
                say("wrote " + System.out.checkError());
            }
            case "stderr-and-stdout" -> {
                for (int i = 0; i < 20000; i++) {
                    System.out.println("line " + i);
                }
                say("wrote " + System.out.checkError());
            }
            case "changed" -> {
                byte[] big = letters(1 << 20);
                Thread changer = new Thread(() -> {
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException e) {
                        return;
                    }
                    Arrays.fill(big, (byte) 'y');
                    say("changed");
                });
                changer.start();
                System.out.write(big);
                System.out.flush();
                changer.join();
                say("wrote " + System.out.checkError());
            }
            case "fos" -> {
                try (FileOutputStream out = new FileOutputStream(path)) {
                    say("opened");
                    out.write(letters(1 << 20));
                    say("wrote");
                }
            }
            case "raf-write" -> {
                try (RandomAccessFile out = new RandomAccessFile(path, "rw")) {
                    say("opened");
                    out.write(letters(1 << 20));
                    say("wrote");
                }
            }
            case "files-out" -> {
                try (OutputStream out = Files.newOutputStream(Path.of(path), StandardOpenOption.WRITE)) {
                    say("opened");
                    out.write(letters(1 << 20));
                    say("wrote");
                }
            }
            case "append" -> {
                try (FileOutputStream out = new FileOutputStream(path, true)) {
                    say("opened");
                    out.write('a');
                    say("wrote");
                }
            }
            case "broken" -> {
                try (FileOutputStream out = new FileOutputStream(path)) {
                    say("opened");
                    out.write(letters(1 << 20));
                    say("wrote");
                } catch (IOException e) {
                    say("threw " + e.getClass().getName() + " " + e.getMessage());
                }
            }
            case "two-system-in" -> {
                Thread first = reader("first", System.in);
                say("main waits");
                Thread.sleep(50);
                Thread second = reader("second", System.in);
                while (second.getState() == Thread.State.NEW || second.getState() == Thread.State.RUNNABLE) {
                    Thread.sleep(5);
                }
                say("states " + first.getState() + " " + second.getState());
                first.join();
                second.join();
            }
            case "two-files" -> {
                try (InputStream in = Files.newInputStream(Path.of(path))) {
                    say("opened");
                    Thread first = reader("first", in);
                    Thread.sleep(50);
                    Thread second = reader("second", in);
                    sayOneBlocks(first, second);
                    first.join();
                    second.join();
                }
            }
            case "two-files-out", "two-data-out" -> {
                OutputStream file = mode.equals("two-files-out")
                        ? Files.newOutputStream(Path.of(path), StandardOpenOption.WRITE)
                        : new java.io.DataOutputStream(new FileOutputStream(path));
                say("opened");
                Runnable write = () -> {
                    try {
                        file.write(letters(1 << 20), 0, 1 << 20);
                    } catch (IOException e) {
                        say("threw " + e.getClass().getName());
                    }
                };
                Thread first = new Thread(write);
                first.start();
                Thread.sleep(50);
                Thread second = new Thread(write);
                second.start();
                sayOneBlocks(first, second);
                first.join();
                second.join();
                file.close();
            }
            case "high-fis", "high-fos" -> {
                // The runtime remembers what each low descriptor number is, and not a high one.
                FileInputStream[] low = new FileInputStream[1100];
                for (int i = 0; i < low.length; i++) {
                    low[i] = new FileInputStream("/dev/null");
                }
                if (mode.equals("high-fis")) {
                    try (FileInputStream in = new FileInputStream(path)) {
                        say("opened");
                        say("read " + describe(bytes, in.read(bytes)));
                    }
                } else {
                    try (FileOutputStream out = new FileOutputStream(path)) {
                        say("opened");
                        out.write(letters(1 << 20));
                        say("wrote");
                    }
                }
                for (FileInputStream file : low) {
                    file.close();
                }
            }
            case "no-descriptors" -> {
                java.util.ArrayList<FileInputStream> all = new java.util.ArrayList<>();
                try {
                    while (true) {
                        // A plain file: opening a device would already make the poller.
                        all.add(new FileInputStream("/etc/hosts"));
                    }
                } catch (IOException full) {
                    say("full");
                }
                say("read " + describe(bytes, System.in.read(bytes)));
                Thread.sleep(50);
                say("slept");
                for (FileInputStream file : all) {
                    file.close();
                }
                say("read " + describe(bytes, System.in.read(bytes)));
            }
            case "replaced" -> {
                say("read " + describe(bytes, System.in.read(bytes)));
                replaceStandardInput();
                say("read " + describe(bytes, System.in.read(bytes)));
            }
            case "stopped-prompt-exit" -> {
                // The terminal is stopped, so the prompt waits, with echo off.
                Thread reading = new Thread(() -> System.console().readPassword("password: "));
                reading.setDaemon(true);
                reading.start();
                try (FileInputStream go = new FileInputStream(path)) {
                    go.read();
                }
                System.exit(0);
            }
            case "console" -> say("read " + System.console().readLine());
            case "password" -> say("read " + new String(System.console().readPassword()));
            case "password-return", "password-exit" -> {
                Thread reading = new Thread(() -> System.console().readPassword("password: "));
                reading.setDaemon(true);
                reading.start();
                // The test writes to the FIFO once it has seen the prompt, when echo is off.
                try (FileInputStream go = new FileInputStream(path)) {
                    go.read();
                }
                if (mode.equals("password-exit")) {
                    System.exit(0);
                }
            }
            case "spinner" -> {
                Thread spinner = new Thread(() -> {
                    while (!done) {
                        // No call that lets another thread run.
                    }
                });
                spinner.setDaemon(true);
                spinner.start();
                say("read " + describe(bytes, System.in.read(bytes)));
            }
            case "close-system-in", "close-fis", "close-raf" -> {
                java.io.Closeable stream = switch (mode) {
                    case "close-system-in" -> System.in;
                    case "close-fis" -> new FileInputStream(path);
                    default -> new RandomAccessFile(path, "r");
                };
                Thread waiting = new Thread(() -> {
                    try {
                        int n = stream instanceof InputStream in ? in.read(bytes)
                                : ((RandomAccessFile) stream).read(bytes);
                        say("read " + describe(bytes, n));
                    } catch (IOException e) {
                        say("threw " + e.getClass().getName() + " " + e.getMessage());
                    }
                });
                waiting.start();
                Thread.sleep(50);
                stream.close();
                say("closed " + waiting.getState());
                waiting.join();
            }
            case "interrupt" -> {
                Thread waiting = reader("waiting", System.in);
                Thread.sleep(50);
                waiting.interrupt();
                say("interrupted " + waiting.getState() + " " + waiting.isInterrupted());
                waiting.join();
            }
            case "interrupt-virtual" -> {
                Thread waiting = Thread.ofVirtual().start(() -> readInto("virtual", System.in));
                Thread.sleep(50);
                waiting.interrupt();
                say("interrupted " + waiting.getState() + " " + waiting.isInterrupted());
                waiting.join();
            }
            case "datagrams" -> {
                FileOutputStream out = new FileOutputStream(FileDescriptor.out);
                for (int i = 0; i < 200; i++) {
                    byte[] datagram = new byte[i % 2 == 0 ? 12288 : 4096];
                    Arrays.fill(datagram, (byte) i);
                    out.write(datagram);
                }
                say("wrote");
            }
            case "records", "records-fifo" -> {
                boolean fifo = mode.equals("records-fifo");
                Thread[] writers = new Thread[2];
                for (int which = 0; which < 2; which++) {
                    byte[] record = new byte[4096];
                    Arrays.fill(record, (byte) ('a' + which));
                    OutputStream out = fifo
                            ? new FileOutputStream(path)
                            : new FileOutputStream(FileDescriptor.out);
                    writers[which] = new Thread(() -> {
                        try {
                            for (int i = 0; i < 200; i++) {
                                out.write(record);
                            }
                        } catch (IOException e) {
                            say("threw " + e.getClass().getName());
                        }
                    });
                }
                for (Thread writer : writers) {
                    writer.start();
                }
                for (Thread writer : writers) {
                    writer.join();
                }
                say("wrote");
            }
            case "callback" -> {
                callbackPath = path;
                sortInC();
            }
            case "devices" -> {
                try (FileInputStream zero = new FileInputStream("/dev/zero");
                        FileOutputStream out = new FileOutputStream(new File("/dev/null"))) {
                    say("read " + zero.read(bytes));
                    out.write(bytes);
                    say("wrote");
                }
            }
            default -> throw new IllegalArgumentException(mode);
        }
        done = true;
    }

    private static String callbackPath;

    /** Waits for each kind of call inside a callback from C, which keeps the thread. */
    private static int compare(MemorySegment first, MemorySegment second) {
        if (callbackPath == null) {
            return 0;
        }
        byte[] bytes = new byte[64];
        try {
            say("in callback");
            say("read " + describe(bytes, System.in.read(bytes)));
            try (FileInputStream in = new FileInputStream(callbackPath)) {
                say("opened");
            }
            System.out.write(letters(1 << 20));
            System.out.flush();
            say("wrote");
        } catch (IOException e) {
            say("threw " + e.getClass().getName());
        }
        callbackPath = null;
        return 0;
    }

    /** Makes descriptor 0 another name of {@code /dev/null}, as C code can. */
    private static void replaceStandardInput() throws Exception {
        Linker linker = Linker.nativeLinker();
        try (Arena arena = Arena.ofConfined()) {
            MethodHandle fopen = linker.downcallHandle(
                    linker.defaultLookup().find("fopen").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            MethodHandle fileno = linker.downcallHandle(
                    linker.defaultLookup().find("fileno").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
            MethodHandle dup2 = linker.downcallHandle(
                    linker.defaultLookup().find("dup2").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            try {
                MemorySegment file = (MemorySegment) fopen.invokeExact(
                        arena.allocateFrom("/dev/null"), arena.allocateFrom("r"));
                int number = (int) fileno.invokeExact(file);
                say("replaced " + (int) dup2.invokeExact(number, 0));
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        }
    }

    private static void sortInC() throws Exception {
        Linker linker = Linker.nativeLinker();
        try (Arena arena = Arena.ofConfined()) {
            MethodHandle qsort = linker.downcallHandle(
                    linker.defaultLookup().find("qsort").orElseThrow(),
                    FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_LONG,
                            ValueLayout.JAVA_LONG, ValueLayout.ADDRESS));
            MethodHandle compare = MethodHandles.lookup().findStatic(BlockedDescriptor.class, "compare",
                    MethodType.methodType(int.class, MemorySegment.class, MemorySegment.class));
            MemorySegment stub = linker.upcallStub(compare,
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
                    arena);
            try {
                qsort.invokeExact(arena.allocate(ValueLayout.JAVA_INT, 2), 2L, 4L, stub);
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        }
    }

    /** Says the two states once one thread waits for the lock that the other holds in its call. */
    private static void sayOneBlocks(Thread first, Thread second) throws InterruptedException {
        while (first.getState() != Thread.State.BLOCKED && second.getState() != Thread.State.BLOCKED) {
            Thread.sleep(5);
        }
        boolean swapped = first.getState() == Thread.State.BLOCKED;
        say("states " + (swapped ? second : first).getState() + " " + (swapped ? first : second).getState());
    }

    private static Thread reader(String name, InputStream in) {
        Thread thread = new Thread(() -> readInto(name, in));
        thread.start();
        return thread;
    }

    private static void readInto(String name, InputStream in) {
        byte[] bytes = new byte[1];
        try {
            say(name + " read " + describe(bytes, in.read(bytes)));
        } catch (IOException e) {
            say(name + " threw " + e.getClass().getName() + " " + e.getMessage());
        }
    }
}
