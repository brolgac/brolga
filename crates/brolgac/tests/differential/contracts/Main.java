// Marked methods for the tests of `@NoAllocation`. One whose name has `Allocates`, and the
// constructor of `Making`, puts something on the heap. `unreached` is never called. Every other
// marked method holds.
import brolga.contract.NoAllocation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.IntSupplier;

public class Main {
    record Point(int x, int y) {}
    static final Point ORIGIN = new Point(0, 0);
    static int[] data = {1, 2, 3};
    static Object sink;
    static String text = "banana";
    static int counter;
    static boolean never;
    static final Object LOCK = new Object();
    static StringBuilder builder = new StringBuilder("x");
    static ArrayList<String> list = new ArrayList<>(List.of("a", "b"));

    static class Lazy { static final Object VALUE; static { counter++; VALUE = new Object(); } }
    static class Plain { static int n; static { n = 3; } }

    interface One { int area(); }
    static final class Square implements One { public int area() { return 4; } }
    interface Quiet { int area(); }
    static final class Q1 implements Quiet { public int area() { return 1; } }
    static final class Q2 implements Quiet { public int area() { return 2; } }
    interface Loud { int area(); }
    static final class L1 implements Loud { public int area() { return 1; } }
    static final class L2 implements Loud { public int area() { return new int[2].length; } }
    static One one = new Square();
    static Quiet quiet = new Q1();
    static Loud loud = new L1();

    static final class Fixed { public int hashCode() { return 1; } }
    static class Open { public int hashCode() { return 2; } }
    static final class Noisy extends Open { public int hashCode() { return new int[1].length; } }
    static HashMap<String, String> byName = new HashMap<>();
    static HashMap<Fixed, String> byFixed = new HashMap<>();
    static HashMap<Open, String> byOpen = new HashMap<>();
    static HashMap<Object, String> byObject = new HashMap<>();
    static final Fixed FIXED = new Fixed();
    static Open open = new Noisy();

    @NoAllocation static Point objectAllocates() { return new Point(1, 2); }
    @NoAllocation static Point objectHolds() { return ORIGIN; }
    @NoAllocation static int arrayAllocates() { return new int[4].length; }
    @NoAllocation static int arrayHolds() { return data.length; }
    static int count(int... values) { return values.length; }
    @NoAllocation static int varargsAllocates() { return count(1, 2); }
    @NoAllocation static int varargsHolds() { return count(data); }
    @NoAllocation static Object boxingAllocates() { return counter + 1000; }
    @NoAllocation static int boxingHolds() { return counter + 1000; }
    @NoAllocation static String stringAllocates() { return "n=" + counter; }
    @NoAllocation static String stringHolds() { return "n=" + 1; }
    @NoAllocation static int lambdaAllocates() { int c = counter; IntSupplier s = () -> c; return s.getAsInt(); }
    @NoAllocation static int lambdaHolds() { IntSupplier s = () -> 7; return s.getAsInt(); }
    @NoAllocation static int iteratorAllocates() { int n = 0; for (String s : list) n += s.length(); return n; }
    @NoAllocation static int iteratorHolds() { int n = 0; for (int i = 0; i < list.size(); i++) n += list.get(i).length(); return n; }
    @NoAllocation static void builderAllocates() { for (int i = 0; i < 100; i++) builder.append('y'); }
    @NoAllocation static int builderHolds() { return builder.length() + builder.charAt(0); }
    @NoAllocation static Object initializerAllocates() { return Lazy.VALUE; }
    @NoAllocation static int initializerHolds() { return Plain.n; }
    @NoAllocation static String runtimeAllocates() { return text.substring(1); }
    @NoAllocation static int runtimeHolds() { return text.indexOf('n'); }
    @NoAllocation static int oneHolds() { return one.area(); }
    @NoAllocation static int severalHolds() { return quiet.area(); }
    @NoAllocation static int severalAllocates() { return loud.area(); }
    static Loud[] louds = {new L2()};
    @NoAllocation static int interfaceElementAllocates() { return louds[0].area(); }
    @NoAllocation static long libraryInitializerAllocates() { return java.lang.foreign.ValueLayout.JAVA_INT.byteSize(); }
    @NoAllocation static String finalKeyHolds() { return byName.get(text); }
    @NoAllocation static String fixedKeyHolds() { return byFixed.get(FIXED); }
    @NoAllocation static String openKeyAllocates() { return byOpen.get(open); }
    static String unknown(Object key) { return byObject.get(key); }
    @NoAllocation static String unknownKeyAllocates(Object key) { return byObject.get(key); }
    @NoAllocation static String knownKeyHolds() { return unknown(FIXED); }

    static void require(int v) { if (v < 0) throw new IllegalArgumentException("negative: " + v); }
    static String describe(int v) { return "bad value " + v; }
    @NoAllocation static void thrownMessageHolds(int v) { if (v < 0) throw new IllegalStateException("negative: " + v); }
    @NoAllocation static void helperMessageHolds(int v) { if (v < 0) throw new IllegalStateException(describe(v)); }
    @NoAllocation static void keptMessageAllocates(int v) { if (v < 0) { sink = describe(v); } }
    @NoAllocation static void requireHolds(int v) { require(v); }
    @NoAllocation static int caughtAllocates(int v) { try { require(v); return 0; } catch (IllegalArgumentException e) { return -1; } }
    @NoAllocation static int otherCatchHolds(int v) { try { require(v); return 0; } catch (UnsupportedOperationException e) { return -1; } }
    @NoAllocation static int implicitAllocates(int i) { try { return data[i]; } catch (ArrayIndexOutOfBoundsException e) { return -1; } }
    @NoAllocation static int implicitHolds(int i) { return data[i]; }
    @NoAllocation static void finallyHolds(int v) { try { require(v); } finally { counter++; } }
    @NoAllocation static void finallyAllocates(int v) { try { require(v); } finally { sink = new Object(); } }
    @NoAllocation static void monitorHolds() { synchronized (LOCK) { counter++; } }
    @NoAllocation static void monitorAllocates() { synchronized (LOCK) { sink = new Object(); } }
    @NoAllocation static void endlessAllocates() { while (true) { sink = new Object(); if (++counter > 3) throw new IllegalStateException(); } }
    @NoAllocation static void endlessHolds() { while (true) { if (++counter > 0) throw new IllegalStateException("at " + counter); } }
    @NoAllocation static void loopThrowHolds() { for (int i = 0; i < data.length; i++) if (data[i] < 0) throw new IllegalStateException("at " + i); }

    static class Own { static final Object KEPT = new Object(); @NoAllocation static Object ownClassHolds() { return KEPT; } }
    static class Made { int v; @NoAllocation Made() { v = 1; } }
    static class Making { Object v; @NoAllocation Making() { v = new Object(); } }
    @NoAllocation static synchronized void lockedClassHolds() { counter++; }
    synchronized void touch() { counter++; }
    @NoAllocation static void unreached() {}

    public static void main(String[] args) {
        byName.put("banana", "y");
        byFixed.put(FIXED, "f");
        byOpen.put(open, "o");
        byOpen.put(new Noisy(), "n");
        byObject.put("k", "v");
        if (args.length > 0) {
            switch (args[0]) {
                case "objectAllocates" -> { objectAllocates(); }
                case "arrayAllocates" -> { arrayAllocates(); }
                case "varargsAllocates" -> { varargsAllocates(); }
                case "boxingAllocates" -> { boxingAllocates(); }
                case "stringAllocates" -> { stringAllocates(); }
                case "lambdaAllocates" -> { lambdaAllocates(); }
                case "iteratorAllocates" -> { iteratorAllocates(); }
                case "builderAllocates" -> { builderAllocates(); }
                case "initializerAllocates" -> { initializerAllocates(); }
                case "runtimeAllocates" -> { runtimeAllocates(); }
                case "severalAllocates" -> { loud = new L2(); severalAllocates(); }
                case "interfaceElementAllocates" -> { interfaceElementAllocates(); }
                case "libraryInitializerAllocates" -> { libraryInitializerAllocates(); }
                case "openKeyAllocates" -> { openKeyAllocates(); }
                case "unknownKeyAllocates" -> { unknownKeyAllocates(new Noisy()); }
                case "keptMessageAllocates" -> { keptMessageAllocates(-1); }
                case "caughtAllocates" -> { caughtAllocates(-1); }
                case "implicitAllocates" -> { implicitAllocates(7); }
                case "finallyAllocates" -> { finallyAllocates(1); }
                case "monitorAllocates" -> { monitorAllocates(); }
                case "endlessAllocates" -> { endlessAllocates(); }
                case "Making" -> { new Making(); }
                default -> throw new AssertionError(args[0]);
            }
            System.out.println("returned");
            return;
        }
        System.out.println(objectHolds() + " " + arrayHolds() + varargsHolds() + " " + boxingHolds()
            + stringHolds() + lambdaHolds() + " " + iteratorHolds() + " " + builderHolds() + " "
            + initializerHolds() + runtimeHolds() + oneHolds() + severalHolds() + finalKeyHolds()
            + fixedKeyHolds() + knownKeyHolds());
        thrownMessageHolds(1); helperMessageHolds(1); requireHolds(1); otherCatchHolds(1);
        implicitHolds(0); finallyHolds(1); monitorHolds(); loopThrowHolds(); lockedClassHolds();
        try { endlessHolds(); } catch (IllegalStateException e) { System.out.println(e.getMessage()); }
        try { loopThrowHolds(); requireHolds(-5); } catch (IllegalArgumentException e) { System.out.println(e.getMessage()); }
        System.out.println(Own.ownClassHolds() != null);
        System.out.println(new Made().v);
    }
}
