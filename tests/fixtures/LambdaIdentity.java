// Which lambda evaluations give the same object. The JVM gives one object per site for a
// lambda or method reference that captures nothing, and a new one for each evaluation that
// captures a value. Serializable lambdas are in gaps/SerializableLambdas.java.

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

public class LambdaIdentity {
    interface Marker {}

    static IntSupplier plain() { return () -> 42; }
    static IntSupplier capturing(int x) { return () -> x; }
    static Supplier<List<String>> constructorRef() { return ArrayList::new; }
    static Function<String, Integer> unboundRef() { return String::length; }
    static Supplier<String> boundRef(String s) { return s::trim; }
    static Function<List<String>, Integer> interfaceRef() { return List::size; }
    static Runnable withMarker() { return (Runnable & Marker) () -> {}; }
    static Supplier<int[]> arrayCtor() { return () -> new int[1]; }

    // A pure initializer that stores a lambda, which runs before main.
    static class Holder {
        static final IntSupplier FIVE = () -> 5;
    }

    static class InProgress {
        static final IntSupplier FIRST = make();
        static final boolean SAME_DURING_INIT = make() == FIRST;
        static IntSupplier make() { return () -> 1; }
    }

    static class Failing {
        static IntSupplier made;
        static {
            made = () -> 2;
            if (made != null) throw new IllegalStateException("init fails");
        }
        static IntSupplier again() { return () -> 3; }
    }

    static String same(Object a, Object b) { return a == b ? "same" : "fresh"; }

    // Small enough to inline, so each caller holds its own copy of the site.
    static Runnable task() { return () -> {}; }
    static Runnable viaFirst() { return task(); }
    static Runnable viaSecond() { return task(); }

    // A site inside a try block, where the lifter adds exception edges.
    static Runnable inTry() {
        try {
            return () -> {};
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static void main(String[] args) {
        System.out.println("plain: " + same(plain(), plain()));
        System.out.println("capturing: " + same(capturing(1), capturing(1)));
        System.out.println("constructor ref: " + same(constructorRef(), constructorRef()));
        System.out.println("unbound ref: " + same(unboundRef(), unboundRef()));
        System.out.println("bound ref: " + same(boundRef("a"), boundRef("a")));
        System.out.println("interface ref: " + same(interfaceRef(), interfaceRef()));
        System.out.println("marker: " + same(withMarker(), withMarker()));
        System.out.println("array lambda: " + same(arrayCtor(), arrayCtor()));
        System.out.println("in-progress init: " + InProgress.SAME_DURING_INIT + " "
            + same(InProgress.make(), InProgress.FIRST));
        try {
            System.out.println(Failing.made);
        } catch (ExceptionInInitializerError e) {
            System.out.println("failing init: " + e.getCause().getMessage());
        }
        try {
            System.out.println(Failing.again());
        } catch (NoClassDefFoundError e) {
            System.out.println("after failed init: NoClassDefFoundError");
        }
        IntSupplier[] seen = new IntSupplier[2];
        for (int i = 0; i < 2; i++) {
            seen[i] = () -> 9;
        }
        System.out.println("loop site: " + same(seen[0], seen[1]));
        System.out.println("inlined copies: " + same(viaFirst(), viaSecond()));
        System.out.println("site in a try block: " + same(inTry(), inTry()));
        int sum = 0;
        for (int i = 0; i < 1000; i++) {
            sum += plain().getAsInt();
        }
        System.out.println("calls through a shared lambda: " + sum);
        System.out.println("pure holder: " + Holder.FIVE.getAsInt());
        System.out.println("library lambda: "
            + same(String.CASE_INSENSITIVE_ORDER, String.CASE_INSENSITIVE_ORDER) + " "
            + String.CASE_INSENSITIVE_ORDER.compare("a", "B"));
    }
}
