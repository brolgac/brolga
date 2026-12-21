public class ThrowsQueryCases {
    static final class CustomChecked extends Exception {}
    static final class CustomAltChecked extends Exception {}
    static final class CustomUnchecked extends RuntimeException {}
    static final class CustomAltUnchecked extends RuntimeException {}
    static final class CustomError extends Error {}

    static final class IntBox implements Comparable<IntBox> {
        final int v;
        IntBox(int v) { this.v = v; }
        @Override public int compareTo(IntBox other) { return Integer.compare(this.v, other.v); }
    }

    enum BadEnum {
        A;
        static final int X = failEnumInit();
        static int failEnumInit() { throw new IllegalStateException("bad enum clinit"); }
    }

    static final class Box {
        final int v;
        Box(int v) { this.v = v; }
    }

    static class Base {
        int work() { return 1; }
    }

    static final class SafeSub extends Base {
        @Override int work() { return 2; }
    }

    static final class ThrowingSub extends Base {
        @Override int work() { throw new CustomUnchecked(); }
    }

    interface Op {
        int apply(int x);
    }

    static final class SafeOp implements Op {
        @Override public int apply(int x) { return x + 1; }
    }

    static final class DivOp implements Op {
        @Override public int apply(int x) { return 10 / x; }
    }

    interface IntFn {
        int run(int x);
    }

    static final class NotCloneable {
        Object doClone() throws CloneNotSupportedException {
            return super.clone();
        }
    }

    static final class BadRuntimeClinit {
        static int x = failInit();
        static int failInit() { throw new IllegalStateException("bad clinit"); }
    }

    static final class BadErrorClinit {
        static int x = failError();
        static int failError() { throw new CustomError(); }
    }

    static final class PureClinit {
        static final int X = 42;
    }

    static int sink;
    static Throwable storedThrowable;

    // --- Explicit throws ---

    static int explicitCustomException(boolean go) throws CustomChecked {
        if (go) throw new CustomChecked();
        return 1;
    }

    static int explicitCustomRuntime(boolean go) {
        if (go) throw new CustomUnchecked();
        return 1;
    }

    static int explicitAssertionError(boolean go) {
        if (go) throw new AssertionError("assert fail");
        return 1;
    }

    static int explicitCustomError(boolean go) {
        if (go) throw new CustomError();
        return 1;
    }

    static int explicitNullThrow(RuntimeException e) {
        if (e == null) throw e;
        return 1;
    }

    // --- Non-`new` throws: multi-cast shared value, field, call result, local slot ---

    static void twoCastThrow(Throwable t, boolean first) throws Throwable {
        throw first ? (CustomChecked) t : (CustomAltChecked) t;
    }

    static void oneCastThrowCastFirst(Throwable t, boolean castArm) throws Throwable {
        throw castArm ? (CustomChecked) t : t;
    }

    static void oneCastThrowUncastFirst(Throwable t, boolean uncastArm) throws Throwable {
        throw uncastArm ? t : (CustomChecked) t;
    }

    static void catchTwoCastRethrow(boolean first) throws Throwable {
        try {
            if (first) throw new CustomChecked();
            throw new CustomAltChecked();
        } catch (Throwable t) {
            throw first ? (CustomChecked) t : (CustomAltChecked) t;
        }
    }

    static void fieldThrow() throws Throwable {
        throw storedThrowable;
    }

    static Throwable makeThrowable(boolean err) {
        return err ? new CustomError() : new CustomChecked();
    }

    static void callResultThrow(boolean err) throws Throwable {
        throw makeThrowable(err);
    }

    static void localSlotThrow(boolean which) throws Throwable {
        Throwable t;
        if (which) {
            t = new CustomChecked();
        } else {
            t = new CustomUnchecked();
        }
        throw t;
    }

    // --- Bridge method (javac synthetic `IntBox.compareTo(Object)` with checkcast) ---

    @SuppressWarnings({"rawtypes", "unchecked"})
    static int bridgeMethodBadCast(Comparable a, Object b) {
        return a.compareTo(b);
    }

    // --- Enum constants lazy class-init callback ---

    static Object[] enumConstantsInit(Class<?> c) {
        return c.getEnumConstants();
    }

    // --- Calls: direct, virtual, interface, lambda ---

    static int directCallThrows(boolean go) {
        return explicitCustomRuntime(go);
    }

    static int virtualCallThrows(Base b) {
        return b.work();
    }

    static int interfaceCallThrows(Op op, int x) {
        return op.apply(x);
    }

    static int lambdaCallThrows(IntFn fn, int x) {
        return fn.run(x);
    }

    // --- Surviving implicit checks (all 6 kinds) ---

    static int implicitNullField(Box b) {
        return b.v;
    }

    static int implicitBounds(int[] a, int i) {
        return a[i];
    }

    static int implicitCast(Object o) {
        return ((Box) o).v;
    }

    static void implicitArrayStore(Object[] a, Object v) {
        a[0] = v;
    }

    static int implicitDivZero(int n) {
        return 100 / n;
    }

    static int implicitNegativeSize(int n) {
        return new int[n].length;
    }

    // --- Class initialization ---

    static int classInitWrapsRuntime() {
        return BadRuntimeClinit.x;
    }

    static int classInitPropagatesError() {
        return BadErrorClinit.x;
    }

    // --- Runtime natives & intrinsics ---

    static char runtimeStringCharAt(String s, int i) {
        return s.charAt(i);
    }

    static double runtimeParseDouble(String s) {
        return Double.parseDouble(s);
    }

    static void runtimeArrayCopy(Object src, Object dst, int len) {
        System.arraycopy(src, 0, dst, 0, len);
    }

    static Object runtimeCloneNotSupported(NotCloneable nc) throws CloneNotSupportedException {
        return nc.doClone();
    }

    // --- Catch narrowing, rethrow, and finally ---

    static int catchAndRethrow(boolean go) {
        try {
            return explicitCustomRuntime(go);
        } catch (CustomUnchecked e) {
            throw e;
        }
    }

    static int catchWrapOther(boolean go) throws CustomChecked {
        try {
            return explicitCustomRuntime(go);
        } catch (CustomUnchecked e) {
            throw new CustomChecked();
        }
    }

    static int finallyPreserves(boolean go) {
        try {
            return explicitCustomRuntime(go);
        } finally {
            sink++;
        }
    }

    static int tryCatchFinallySharedHandler(boolean a, boolean b) throws CustomChecked {
        try {
            if (a) throw new CustomUnchecked();
            return 1;
        } catch (CustomUnchecked e) {
            if (b) throw new CustomChecked();
            return 2;
        } finally {
            sink++;
        }
    }

    static int throwEither(boolean which) throws CustomChecked {
        if (which) throw new CustomUnchecked();
        throw new CustomChecked();
    }

    static int catchNarrowLeavesSibling(boolean which) throws CustomChecked {
        try {
            return throwEither(which);
        } catch (CustomUnchecked e) {
            return 0;
        }
    }

    static int multiCatchNarrows(int which) throws CustomChecked {
        try {
            if (which == 0) throw new CustomUnchecked();
            if (which == 1) throw new CustomAltUnchecked();
            throw new CustomChecked();
        } catch (CustomUnchecked | CustomAltUnchecked e) {
            return 0;
        }
    }

    static int nestedTryOuterCatchesInnerAndHandler(int mode) throws CustomAltChecked {
        try {
            try {
                if (mode == 0) throw new CustomUnchecked();
                if (mode == 1) throw new CustomChecked();
                throw new CustomAltChecked();
            } catch (CustomUnchecked e) {
                throw new CustomChecked();
            }
        } catch (CustomChecked e) {
            return 0;
        }
    }

    // --- Recursion and mutual recursion ---

    static int mutualRecA(int n) {
        if (n <= 0) return 0;
        return mutualRecB(n - 1);
    }

    static int mutualRecB(int n) {
        if (n == 0) throw new CustomUnchecked();
        return mutualRecA(n - 1);
    }

    // --- Paired must-not-appear (eliminated checks, caught exceptions, pure clinit, safe cycle) ---

    static int noThrowPureMath(int x) {
        return (x / 7) + new int[4].length;
    }

    static int noThrowEliminatedNull(int x) {
        Box b = new Box(x);
        return b.v;
    }

    static int noThrowEliminatedBounds(int x) {
        int[] a = new int[4];
        a[0] = x;
        int s = 0;
        for (int i = 0; i < a.length; i++) {
            s += a[i];
        }
        return s;
    }

    static int noThrowEliminatedCast(int x) {
        Object o = new Box(x);
        return ((Box) o).v;
    }

    static Box[] noThrowEliminatedArrayStore(int x) {
        Box[] a = new Box[1];
        a[0] = new Box(x);
        return a;
    }

    static int noThrowCaughtExact(boolean go) {
        try {
            return explicitCustomRuntime(go);
        } catch (CustomUnchecked e) {
            return 0;
        }
    }

    static int noThrowCaughtSuper(boolean go) {
        try {
            return explicitCustomRuntime(go);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    static int noThrowPureClinit() {
        return PureClinit.X;
    }

    static int noThrowRecA(int n) {
        if (n <= 0) return 0;
        return noThrowRecB(n - 1) + 1;
    }

    static int noThrowRecB(int n) {
        if (n <= 0) return 0;
        return noThrowRecA(n - 1) + 1;
    }

    // --- Overloaded methods for CLI disambiguation ---

    static int overloaded(int x) {
        return x + 1;
    }

    static int overloaded(int x, int y) {
        return x / y;
    }

    interface Action {
        void run() throws Throwable;
    }

    static void probe(String methodName, Action action) {
        try {
            action.run();
            System.out.println("OK " + methodName);
        } catch (Throwable t) {
            System.out.println("THREW " + methodName + "=" + t.getClass().getName().replace('.', '/'));
        }
    }

    public static void main(String[] args) {
        Box box = new Box(7);
        Base safeSub = new SafeSub();
        Base throwSub = new ThrowingSub();
        Op safeOp = new SafeOp();
        Op divOp = new DivOp();
        IntFn safeLambda = x -> x + 1;
        IntFn throwLambda = x -> { if (x < 0) throw new CustomUnchecked(); return x; };
        int[] arr = new int[] { 1, 2 };
        String[] strArr = new String[1];
        Object[] objArr = new Object[1];
        NotCloneable nc = new NotCloneable();
        IntBox intBox1 = new IntBox(1);
        IntBox intBox2 = new IntBox(2);

        // Warm non-throwing paths so reachability & optimizer see realistic callers.
        probe("warm_ok", () -> {
            sink += explicitCustomException(false);
            sink += explicitCustomRuntime(false);
            sink += explicitAssertionError(false);
            sink += explicitCustomError(false);
            sink += explicitNullThrow(new CustomUnchecked());
            sink += bridgeMethodBadCast(intBox1, intBox2);
            sink += directCallThrows(false);
            sink += virtualCallThrows(safeSub);
            sink += interfaceCallThrows(safeOp, 1);
            sink += lambdaCallThrows(safeLambda, 1);
            sink += implicitNullField(box);
            sink += implicitBounds(arr, 0);
            sink += implicitCast(box);
            implicitArrayStore(objArr, box);
            sink += implicitDivZero(2);
            sink += implicitNegativeSize(2);
            sink += runtimeStringCharAt("ab", 0);
            sink += (int) runtimeParseDouble("1.5");
            runtimeArrayCopy(arr, arr, 1);
            sink += catchAndRethrow(false);
            sink += catchWrapOther(false);
            sink += finallyPreserves(false);
            sink += tryCatchFinallySharedHandler(false, false);
            sink += tryCatchFinallySharedHandler(true, false);
            sink += catchNarrowLeavesSibling(true);
            sink += multiCatchNarrows(0);
            sink += multiCatchNarrows(1);
            sink += nestedTryOuterCatchesInnerAndHandler(0);
            sink += nestedTryOuterCatchesInnerAndHandler(1);
            sink += mutualRecA(0);
            sink += noThrowPureMath(14);
            sink += noThrowEliminatedNull(3);
            sink += noThrowEliminatedBounds(3);
            sink += noThrowEliminatedCast(3);
            sink += noThrowEliminatedArrayStore(3).length;
            sink += noThrowCaughtExact(true);
            sink += noThrowCaughtSuper(true);
            sink += noThrowPureClinit();
            sink += noThrowRecA(4);
            sink += overloaded(1);
            sink += overloaded(4, 2);
        });

        // Positive JVM evidence: each call throws and records the exact runtime class.
        probe("explicitCustomException", () -> explicitCustomException(true));
        probe("explicitCustomRuntime", () -> explicitCustomRuntime(true));
        probe("explicitAssertionError", () -> explicitAssertionError(true));
        probe("explicitCustomError", () -> explicitCustomError(true));
        probe("explicitNullThrow", () -> explicitNullThrow(null));
        probe("twoCastThrow", () -> twoCastThrow(new CustomChecked(), true));
        probe("twoCastThrow", () -> twoCastThrow(new CustomAltChecked(), false));
        probe("twoCastThrow", () -> twoCastThrow(new CustomUnchecked(), true));
        probe("oneCastThrowCastFirst", () -> oneCastThrowCastFirst(new CustomChecked(), true));
        probe("oneCastThrowCastFirst", () -> oneCastThrowCastFirst(new CustomError(), false));
        probe("oneCastThrowUncastFirst", () -> oneCastThrowUncastFirst(new CustomError(), true));
        probe("oneCastThrowUncastFirst", () -> oneCastThrowUncastFirst(new CustomChecked(), false));
        probe("catchTwoCastRethrow", () -> catchTwoCastRethrow(true));
        probe("catchTwoCastRethrow", () -> catchTwoCastRethrow(false));
        storedThrowable = new CustomChecked();
        probe("fieldThrow", () -> fieldThrow());
        storedThrowable = new CustomError();
        probe("fieldThrow", () -> fieldThrow());
        probe("callResultThrow", () -> callResultThrow(true));
        probe("callResultThrow", () -> callResultThrow(false));
        probe("localSlotThrow", () -> localSlotThrow(true));
        probe("localSlotThrow", () -> localSlotThrow(false));
        probe("bridgeMethodBadCast", () -> bridgeMethodBadCast(intBox1, "not-an-intbox"));
        probe("enumConstantsInit", () -> enumConstantsInit(BadEnum.class));
        probe("enumConstantsInit", () -> enumConstantsInit(BadEnum.class));
        probe("directCallThrows", () -> directCallThrows(true));
        probe("virtualCallThrows", () -> virtualCallThrows(throwSub));
        probe("interfaceCallThrows", () -> interfaceCallThrows(divOp, 0));
        probe("lambdaCallThrows", () -> lambdaCallThrows(throwLambda, -1));
        probe("implicitNullField", () -> implicitNullField(null));
        probe("implicitBounds", () -> implicitBounds(arr, 5));
        probe("implicitCast", () -> implicitCast("not-a-box"));
        probe("implicitArrayStore", () -> implicitArrayStore(strArr, box));
        probe("implicitDivZero", () -> implicitDivZero(0));
        probe("implicitNegativeSize", () -> implicitNegativeSize(-1));
        probe("classInitWrapsRuntime", () -> classInitWrapsRuntime());
        probe("classInitWrapsRuntime", () -> classInitWrapsRuntime());
        probe("classInitPropagatesError", () -> classInitPropagatesError());
        probe("classInitPropagatesError", () -> classInitPropagatesError());
        probe("runtimeStringCharAt", () -> runtimeStringCharAt("ab", 9));
        probe("runtimeParseDouble", () -> runtimeParseDouble("nope"));
        probe("runtimeArrayCopy", () -> runtimeArrayCopy(arr, arr, 99));
        probe("runtimeArrayCopy", () -> runtimeArrayCopy(arr, strArr, 1));
        probe("runtimeCloneNotSupported", () -> runtimeCloneNotSupported(nc));
        probe("catchAndRethrow", () -> catchAndRethrow(true));
        probe("catchWrapOther", () -> catchWrapOther(true));
        probe("finallyPreserves", () -> finallyPreserves(true));
        probe("tryCatchFinallySharedHandler", () -> tryCatchFinallySharedHandler(true, true));
        probe("catchNarrowLeavesSibling", () -> catchNarrowLeavesSibling(false));
        probe("multiCatchNarrows", () -> multiCatchNarrows(2));
        probe("nestedTryOuterCatchesInnerAndHandler", () -> nestedTryOuterCatchesInnerAndHandler(2));
        probe("mutualRecA", () -> mutualRecA(3));
        probe("mutualRecB", () -> mutualRecB(2));
    }
}
