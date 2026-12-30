import org.jspecify.annotations.*;
@NullMarked
public class Flow {
    static @Nullable String field;
    static String target = "x";
    static @Nullable String maybe(boolean b) { return b ? null : "x"; }
    static void take(String x) {}
    static void badCall(@Nullable String x) { x.length(); }
    static int badField(@Nullable Flow x) { return x.number; }
    int number;
    static int badArray(int @Nullable [] a) { return a[0]; }
    static void badArrayStore(int @Nullable [] a) { a[0] = 1; }
    static int badLength(int @Nullable [] a) { return a.length; }
    static void badMonitor(@Nullable Object a) { synchronized(a) {} }
    static void badThrow(@Nullable RuntimeException a) { throw a; }
    static int badUnbox(@Nullable Integer a) { return a; }
    static int badSwitch(@Nullable String a) { return switch(a) { case "a" -> 1; default -> 2; }; }
    static void badEach(java.util.@Nullable List<String> a) { for (String x : a) {} }
    static void badArgument(@Nullable String x) { take(x); }
    static void badStore(@Nullable String x) { target = x; }
    static String badReturn(@Nullable String x) { return x; }
    static void safeFieldTest() { if (field != null) field.length(); }
    static void badReassign(@Nullable String x) { if (x != null) { x = null; x.length(); } }
    static void badCopy(@Nullable String x) { String y = "x"; x = y; x = null; if (y != null) x.length(); }
    static void badHandler() { String x = "x"; try { x = null; throw new RuntimeException(); } catch (RuntimeException e) { x.length(); } }
    static void badJoin(boolean b) { String x = "x"; if (b) x = null; x.length(); }
    static void safeAssert(@Nullable String x) { assert x != null; x.length(); }
    static void safeBoolean(@Nullable String x) { boolean b = x != null; if (b) x.length(); }
    static void badLoop() { String x = "x"; for (int i=0;i<2;i++) { x.length(); x=null; } }
    static void safeDirectNonNullCondition() { if(new Object()==null) field.length(); }
    static void safeDirectNullCondition() { if((Object)null!=null) field.length(); }
    static void safeDirectNullInstance() { if((Object)null instanceof String) field.length(); }
    static void badFalseInstance(@Nullable Object x) { if(!(x instanceof String)) x.toString(); }
    static void safeImpossible() { String x="x"; if (x==null) x.length(); }
    static void safeCapture(@Nullable String x) { if(x!=null) { Runnable r=()->x.length(); r.run(); } }
    static void badCapture(@Nullable String x) { Runnable r=()->x.length(); r.run(); }
    static int safeArray(int[] a) { return a[0]+a.length; }
    static void safeArrayStore(int[] a) { a[0]=1; }
    static int safeField(Flow a) { return a.number; }
    static void safeMonitor(Object a) { synchronized(a) {} }
    static void safeThrow(RuntimeException e) { throw e; }
    static int safeUnbox(Integer n) { return n; }
    static int safeSwitch(String a) { return switch(a) { case "a" -> 1; default -> 2; }; }
    static void safeEach(java.util.List<String> a) { for(String s:a) {} }
    static String safeReturn(String x) { take(x); target=x; return x; }
    static void badInstanceStore(@Nullable String x, Flow f) { f.text=x; }
    String text="x";
    static int badLocalElements(String[] args) { @Nullable String[] a=args; return a[0].length(); }
    static int safeLocalRoot(String[] args) { String @Nullable [] a=args; return a.length; }
    static int badElements(@Nullable String[] a) { return a[0].length(); }
    static int safeElements(String[] a) { return a[0].length(); }
    @NullUnmarked static String unknown() { return null; }
    static void safeUnknownArgument() { take(unknown()); }
    static java.util.function.Supplier<String> safeLambdaReturn() { return ()->null; }
    static <T> T generic(T value) { return value; }
    static <T> @NonNull T explicitlyNonNull(@NonNull T value) { return value; }
    static <T> @Nullable T explicitlyNullable(@Nullable T value) { return value; }
    static void safeGeneric() { generic(unknown()).toString(); }
    static void badGenericNullable() { explicitlyNullable(null).toString(); }
    static void badUnknownJoin(boolean b) { String x=unknown(); if(b) x=null; x.length(); }
    static void safeUnknownJoin(boolean b) { String x=unknown(); if(b) x="x"; x.length(); }
    static void badCopyJoin(@Nullable String x, @Nullable String z, boolean b) { String y=x; if(b) y=z; if(x!=null) y.length(); }
    static void safeCopyJoin(@Nullable String x, boolean b) { String y; if(b) y=x; else y=x; if(x!=null) y.length(); }
    static @Nullable String[] arrayField;
    static int badFieldElements() { return arrayField[0].length(); }
    static @Nullable String[] elements() { return arrayField; }
    static int badReturnedElements() { return elements()[0].length(); }
    static void badOnceAfterDereference(@Nullable String x) { x.length(); x.length(); }
    static void safeNonnullPatternSwitch(Object x) { switch(x) { case null -> x.toString(); case String s -> s.length(); default -> {} } }
    static void safeIf(@Nullable String x) { if (x != null) x.length(); }
    static void safeElse(@Nullable String x) { if (x == null) return; x.length(); }
    static void safeWhile(@Nullable String x) { while(x != null) { x.length(); x=null; } }
    static void safeFor(@Nullable String x) { for(;x != null;x=null) x.length(); }
    static int safeTernary(@Nullable String x) { return x == null ? 0 : x.length(); }
    static boolean safeAnd(@Nullable String x) { return x != null && x.length() > 0; }
    static boolean safeOr(@Nullable String x) { return x == null || x.length() > 0; }
    static void safeNot(@Nullable String x) { if (!(x == null)) x.length(); }
    static void safeInstance(@Nullable Object x) { if (x instanceof String) x.toString(); }
    static void safePattern(@Nullable Object x) { if (x instanceof String s) s.length(); }
    static void safePatternSwitch(@Nullable Object x) { switch(x) {case null -> {} case String s -> s.length(); default -> {}} }
    static void safeBreak(@Nullable String x) { while (true) { if (x == null) break; x.length(); break; } }
    static void safeContinue(@Nullable String x) { for(int i=0;i<2;i++) { if(x == null) continue; x.length(); } }
    static void safeThrow(@Nullable String x) { if(x == null) throw new RuntimeException(); x.length(); }
    static void safeCopy(@Nullable String x) { String y=x; if(x!=null) y.length(); }
    static void safeCopyReassign(@Nullable String x) { String y=x; x="x"; if(y!=null) {y.length(); x.length();} }
    static void safeLocalField() { String x=field; if(x!=null) x.length(); }
    static void safeRequire(@Nullable String x) { java.util.Objects.requireNonNull(x); x.length(); }
    static void safeRequireMessage(@Nullable String x) { java.util.Objects.requireNonNull(x,"x"); x.length(); }
    static void safeRequireSupplier(@Nullable String x) { java.util.Objects.requireNonNull(x,()->"x"); x.length(); }
    static void badRequireCatch() { String x=null; try { java.util.Objects.requireNonNull(x); } catch(NullPointerException e) {x.length();} }
    static void safeUnknown() { System.out.toString(); }
    static void safeEquals() { new Pair(1).equals(null); }
    record Pair(int value) {}
}
