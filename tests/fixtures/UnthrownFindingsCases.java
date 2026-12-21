import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

/**
 * Paired fixture for `--check --check-exceptions=immediate` and `--check-exceptions=transitive`.
 *
 * `main` probes every throwing method on the real JVM so tests verify against the JVM oracle
 * which methods genuinely throw and which catch handlers genuinely run.
 */
public class UnthrownFindingsCases {

    public static class CustomChecked extends Exception {
        public CustomChecked(String msg) {
            super(msg);
        }
    }

    public static class OtherChecked extends Exception {
        public OtherChecked(String msg) {
            super(msg);
        }
    }

    // --- Interfaces and class hierarchies for contract and override rules ---

    public interface Source {
        int read() throws IOException;
    }

    /** Implements Source without throwing; contract covers `throws IOException`. */
    public static class SilentSource implements Source {
        @Override
        public int read() throws IOException {
            return 7;
        }
    }

    /** Implements AutoCloseable (`throws Exception`) with a narrower checked exception. */
    public static class NarrowCloseable implements AutoCloseable {
        @Override
        public void close() throws IOException {
        }
    }

    public static class BaseWorker {
        public int work(boolean fail) throws CustomChecked {
            if (fail) {
                throw new CustomChecked("base");
            }
            return 1;
        }
    }

    /** Overrides BaseWorker.work without throwing; superclass contract covers it. */
    public static class SilentChild extends BaseWorker {
        @Override
        public int work(boolean fail) throws CustomChecked {
            return 2;
        }
    }

    /** Base body does not throw, but its override does; downward override rule covers it. */
    public static class BaseWithThrowingOverride {
        public int step(boolean fail) throws CustomChecked {
            return 0;
        }
    }

    public static class ThrowingOverride extends BaseWithThrowingOverride {
        @Override
        public int step(boolean fail) throws CustomChecked {
            if (fail) {
                throw new CustomChecked("override");
            }
            return 3;
        }
    }

    /** Overrides Object.clone() without calling super.clone(); Object contract covers it. */
    public static class CloneOverride {
        @Override
        public Object clone() throws CloneNotSupportedException {
            return new CloneOverride();
        }
    }

    /** Calls super.clone() without implementing Cloneable, so it genuinely throws. */
    public static class ThrowingClone {
        @Override
        public Object clone() throws CloneNotSupportedException {
            return super.clone();
        }
    }

    /** Generic superclass + subclass that makes javac emit a synthetic bridge method. */
    public static class GenericBox<T> {
        public T get(boolean fail) throws CustomChecked {
            if (fail) {
                throw new CustomChecked("generic");
            }
            return null;
        }
    }

    public static class StringBox extends GenericBox<String> {
        @Override
        public String get(boolean fail) throws CustomChecked {
            if (fail) {
                throw new CustomChecked("string");
            }
            return "ok";
        }
    }

    public static abstract class AbstractContract {
        public abstract int act() throws IOException;
    }

    public static class ConcreteContract extends AbstractContract {
        @Override
        public int act() throws IOException {
            return 9;
        }
    }

    @FunctionalInterface
    public interface ThrowingTask {
        void run() throws IOException;
    }

    public enum Mode {
        ALPHA,
        BETA
    }

    /** Switch over an enum makes javac emit a synthetic `$SwitchMap` class catching NoSuchFieldError. */
    public static int switchEnum(Mode m) {
        switch (m) {
            case ALPHA:
                return 1;
            case BETA:
                return 2;
            default:
                return 0;
        }
    }

    // --- MUST APPEAR: LocalUnthrownDeclaredException ---

    public static int localDeadChecked(int x) throws IOException {
        return x + 1;
    }

    public static int localDeadAfterCatch(boolean b) throws IOException {
        try {
            if (b) {
                throw new IOException("caught");
            }
            return 1;
        } catch (IOException e) {
            return 2;
        }
    }

    /** IOException escapes; OtherChecked never does. */
    public static int localDeadPartialClause(boolean fail) throws IOException, OtherChecked {
        if (fail) {
            throw new IOException("partial");
        }
        return 3;
    }

    /** Declares checked Exception, but only throws unchecked IllegalArgumentException. */
    public static int localDeadExceptionWithUnchecked(boolean fail) throws Exception {
        if (fail) {
            throw new IllegalArgumentException("unchecked");
        }
        return 4;
    }

    /** Declares IOException, but ByteArrayInputStream.readAllBytes() does not throw IOException in JDK 25. */
    public static int localDeadByteArrayReadAllBytes(byte[] data) throws IOException {
        return new ByteArrayInputStream(data).readAllBytes().length;
    }

    // --- MUST APPEAR ONLY IN WHOLE-PROGRAM: WholeProgramUnthrownDeclaredException ---

    public static int wholeProgramDeadViaInterface(Source s) throws IOException {
        return s.read();
    }

    public static int wholeProgramDeadViaStdlibClose(byte[] data) throws IOException {
        try (InputStream in = new ByteArrayInputStream(data)) {
            return in.read();
        }
    }

    /** Direct ByteArrayInputStream.close() declares throws IOException in JDK 25, so not locally dead. */
    public static int wholeProgramDeadViaByteArrayInputStreamClose(byte[] data) throws IOException {
        try (ByteArrayInputStream in = new ByteArrayInputStream(data)) {
            return in.read();
        }
    }

    public static int wholeProgramDeadViaAbstractBase(AbstractContract ac) throws IOException {
        return ac.act();
    }

    // --- MUST APPEAR: LocalUnreachableCatch ---

    public static int localUnreachableCatch(int a, int b) {
        try {
            return a + b;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // --- MUST APPEAR ONLY IN WHOLE-PROGRAM: WholeProgramUnreachableCatch ---

    public static int wholeProgramUnreachableCheckedCatch(Source s) {
        try {
            return s.read();
        } catch (IOException e) {
            return -2;
        }
    }

    private static int pureHelper(int x) {
        return x * 2 + 1;
    }

    public static int wholeProgramUnreachableUncheckedCatch(int x) {
        try {
            return pureHelper(x);
        } catch (IllegalArgumentException e) {
            return -3;
        }
    }

    // --- MUST NOT APPEAR: actually thrown checked exceptions & reachable catches ---

    public static int actuallyThrowsChecked(boolean fail) throws CustomChecked {
        if (fail) {
            throw new CustomChecked("real");
        }
        return 10;
    }

    public static int actuallyThrowsSubclass(boolean fail) throws IOException {
        if (fail) {
            throw new FileNotFoundException("missing");
        }
        return 11;
    }

    private static int superDeclared(boolean fail) throws Exception {
        if (fail) {
            throw new CustomChecked("via-super");
        }
        return 12;
    }

    public static int actuallyThrowsViaSuperCallee(boolean fail) throws CustomChecked {
        try {
            return superDeclared(fail);
        } catch (CustomChecked e) {
            throw e;
        } catch (Exception e) {
            return 0;
        }
    }

    public static int reachableCatch(boolean fail) {
        try {
            return actuallyThrowsChecked(fail);
        } catch (CustomChecked e) {
            return 99;
        }
    }

    public static int tryFinallyAndVmErrorCatch(int x) {
        int r = 0;
        try {
            r = x + 1;
        } catch (OutOfMemoryError e) {
            r = -10;
        } catch (Throwable t) {
            r = -11;
        } finally {
            r += 1;
        }
        return r;
    }

    // --- MUST NOT APPEAR: unchecked throws, conventions, lambdas, unreachable ---

    public static int declaresUnchecked(int x) throws IllegalArgumentException, AssertionError {
        return x;
    }

    public static void cleanNoThrows() {
    }

    public static void runTask(ThrowingTask t) {
        try {
            t.run();
        } catch (IOException e) {
            // handled
        }
    }

    /** Never called from main, so pruned by reachability. */
    public static void unreachableDeadThrows() throws CustomChecked {
    }

    private interface Probe {
        void run() throws Throwable;
    }

    private static void probe(String name, Probe p) {
        try {
            p.run();
            System.out.println(name + ":NONE");
        } catch (Throwable t) {
            System.out.println(name + ":" + t.getClass().getName().replace('.', '/'));
        }
    }

    public static void main(String[] args) throws Exception {
        Source src = new SilentSource();
        NarrowCloseable nc = new NarrowCloseable();
        nc.close();
        BaseWorker bw = new BaseWorker();
        BaseWorker sc = new SilentChild();
        BaseWithThrowingOverride baseOv = new BaseWithThrowingOverride();
        BaseWithThrowingOverride realOv = new ThrowingOverride();
        CloneOverride co = new CloneOverride();
        ThrowingClone tc = new ThrowingClone();
        GenericBox<String> gb = new GenericBox<>();
        GenericBox<String> sb = new StringBox();
        AbstractContract ac = new ConcreteContract();

        probe("actuallyThrowsChecked", () -> actuallyThrowsChecked(true));
        probe("actuallyThrowsSubclass", () -> actuallyThrowsSubclass(true));
        probe("actuallyThrowsViaSuperCallee", () -> actuallyThrowsViaSuperCallee(true));
        probe("localDeadPartialClause", () -> localDeadPartialClause(true));
        probe("localDeadExceptionWithUnchecked", () -> localDeadExceptionWithUnchecked(true));
        probe("BaseWorker.work", () -> bw.work(true));
        probe("SilentChild.work", () -> sc.work(true));
        probe("BaseWithThrowingOverride.step", () -> baseOv.step(true));
        probe("ThrowingOverride.step", () -> realOv.step(true));
        probe("CloneOverride.clone", () -> co.clone());
        probe("ThrowingClone.clone", () -> tc.clone());
        probe("GenericBox.get", () -> gb.get(true));
        probe("StringBox.get", () -> sb.get(true));
        probe("ConcreteContract.act", () -> ac.act());
        probe("localDeadChecked", () -> localDeadChecked(1));
        probe("localDeadAfterCatch", () -> localDeadAfterCatch(true));
        probe("localDeadByteArrayReadAllBytes", () -> localDeadByteArrayReadAllBytes(new byte[] {1}));
        probe("wholeProgramDeadViaInterface", () -> wholeProgramDeadViaInterface(src));
        probe("wholeProgramDeadViaStdlibClose", () -> wholeProgramDeadViaStdlibClose(new byte[] {1}));
        probe("wholeProgramDeadViaByteArrayInputStreamClose", () -> wholeProgramDeadViaByteArrayInputStreamClose(new byte[] {1}));
        probe("wholeProgramDeadViaAbstractBase", () -> wholeProgramDeadViaAbstractBase(ac));
        probe("declaresUnchecked", () -> declaresUnchecked(1));

        System.out.println("switchEnum=" + switchEnum(Mode.ALPHA));

        System.out.println("reachableCatch=" + reachableCatch(true));
        System.out.println("localUnreachableCatch=" + localUnreachableCatch(1, 2));
        System.out.println("wpUnreachableChecked=" + wholeProgramUnreachableCheckedCatch(src));
        System.out.println("wpUnreachableUnchecked=" + wholeProgramUnreachableUncheckedCatch(3));
        System.out.println("tryFinallyVm=" + tryFinallyAndVmErrorCatch(5));

        // Exercise lambda bodies (throwing and non-throwing) and method reference against
        // ThrowingTask (`throws IOException`).
        runTask(() -> {
            if (args.length < 0) {
                throw new IOException("never");
            }
        });
        runTask(() -> {
        });
        runTask(UnthrownFindingsCases::cleanNoThrows);
    }
}
