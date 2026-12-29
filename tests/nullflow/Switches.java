import org.jspecify.annotations.*;
@NullMarked public class Switches {
 enum E { A, B }
 sealed interface S permits R, T {}
 record R(@Nullable String text) implements S {}
 record T(int n) implements S {}
 record Nest(R r) {}
 static int safeString(@Nullable String x) { String y=x; return switch(x) { case null -> 0; case "a" -> y.length(); default -> y.length(); }; }
 static int safeShared(@Nullable String x) { return switch(x) { case "a" -> x.length(); case null, default -> x==null?0:x.length(); }; }
 static int badString(@Nullable String x) { return switch(x) { case "a" -> 0; case null, default -> x.length(); }; }
 static int safeEnum(@Nullable E x) { E y=x; return switch(x) { case null -> 0; case A -> y.ordinal(); case B -> y.ordinal(); }; }
 static int badEnum(@Nullable E x) { return switch(x) { case null -> x.ordinal(); case A, B -> 0; }; }
 static int safeSealed(@Nullable S x) { S y=x; return switch(x) { case null -> 0; case R r -> y.hashCode(); case T t -> y.hashCode(); }; }
 static int badSealed(@Nullable S x) { return switch(x) { case R r -> 0; case null, default -> x.hashCode(); }; }
 static int safeRecord(@Nullable R x) { return switch(x) { case null -> 0; case R(var s) -> x.hashCode()+(s==null?0:s.length()); }; }
 static int badRecord(R x) { return switch(x) { case R(var s) -> s.length(); }; }
 static int safeNestedRecord(@Nullable Nest x) { return switch(x) { case null -> 0; case Nest(R(var s)) -> x.hashCode()+(s==null?0:s.length()); }; }
 static int badNestedRecord(Nest x) { return switch(x) { case Nest(R(var s)) -> s.length(); }; }
 static int safeGuard(@Nullable Object x) { Object y=x; return switch(x) { case null -> 0; case String s when s.isEmpty() -> y.hashCode(); default -> y.hashCode(); }; }
 static int badGuard(@Nullable Object x) { return switch(x) { case String s when s.isEmpty() -> 0; case null, default -> x.hashCode(); }; }
 static int safeYield(@Nullable String x) { String y=switch(x) { case null: yield ""; default: yield x; }; return y.length(); }
 static int badYield(@Nullable String x) { String y=switch(x) { case null: yield x; default: yield ""; }; return y.length(); }
 static int safeFall(@Nullable String x) { switch(x) { case null: return 0; case "a": x.length(); default: return x.length(); } }
 static int badFall(@Nullable String x) { switch(x) { case null: x.length(); default: return 0; } }
 static int safeOldEnum(@Nullable E e) { if(e==null)return 0; switch(e){case A:return e.ordinal();case B:return e.ordinal();}return 0; }
 static int badOldEnum(@Nullable E e) { switch(e){case A:return 0;case B:return 1;}return 0; }
 static int safeOldString(@Nullable String x) { if(x==null)return 0; switch(x){case "a":return x.length();default:return x.length();} }
 static int badOldString(@Nullable String x) { switch(x){case "a":return 0;default:return 1;} }
 static int safeOld(@Nullable String x, int n) { if(x==null)return 0; switch(n) { case 1: x.length(); case 2: return x.length(); } return x.length(); }
 static int badOld(@Nullable String x, int n) { switch(n) { case 1: return x.length(); } return 0; }
 static int safeNested(@Nullable String x, @Nullable E e) { return switch(x) { case null -> 0; default -> switch(e) {case null -> x.length(); default -> x.length()+e.ordinal();}; }; }
 static int badNested(@Nullable String x, @Nullable E e) { return switch(x) { case null -> switch(e) {case null -> x.length(); default -> 0;}; default -> 0; }; }
 static Runnable safeBoundReference(@Nullable String x) { return x::length; }
 static int safeStrict(@Nullable Object x) { return switch(x) {case String s -> s.length(); default -> x.hashCode();}; }
 static int badStrict(@Nullable Object x, @Nullable String y) { return switch(x) {case String s -> s.length(); default -> y.length();}; }
 static void safeCopies(@Nullable String x) { String y=x; Runnable r=()->{if(y!=null)x.length();}; r.run(); }
 static void badCopies(@Nullable String x, @Nullable String y) { Runnable r=()->{if(y!=null)x.length();}; r.run(); }
 static void safeLocal(@Nullable String x) { if(x!=null) { class Local {int safeRead(){return x.length();}} new Local().safeRead(); } }
 static void safeLocalGuard(@Nullable String x) { class Local {int safeRead(){if(x==null)return 0;return x.length();}} new Local().safeRead(); }
 static void safeLocalCopies(@Nullable String x) { String y=x; class Local {int safeRead(){if(y==null)return 0;return x.length();}} new Local().safeRead(); }
 static void badLocal(@Nullable String x) { class Local {int badRead(){return x.length();}} new Local().badRead(); }
 static void safeAnonymous(@Nullable String x) { if(x!=null)new Runnable(){ public void run(){x.length();}}.run(); }
 static void badAnonymous(@Nullable String x) { new Runnable(){ public void run(){x.length();}}.run(); }
}
