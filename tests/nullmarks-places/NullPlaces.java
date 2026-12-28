package app;
import org.jspecify.annotations.*;
@NullMarked class StaticInitLocal {
 static { class InClinit { @Nullable InClinit self; InClinit(@Nullable StaticInitLocal maybeOuter) {} } new InClinit(null); }
}
@NullMarked class A$B { class Inner {} @Nullable A$B.Inner outer; A$B.@Nullable Inner inner; }
@NullMarked class MarkedLambdaHost {
 @NullUnmarked static void unmarked() { Runnable r=()-> { class InLambda {String field;void take(String s){}} new InLambda(); Object a=new Object(){String field;void take(String s){}}; };r.run(); }
}
@NullUnmarked class PlainLambdaHost {
 @NullMarked static void marked() { Runnable r=()-> { class InLambda {String field;void take(String s){}} new InLambda(); Object a=new Object(){String field;void take(String s){}}; };r.run(); }
}
@NullMarked class PlainCapture {
 static void m(@Nullable String captured) { class Local { Local(String text){String copy=captured;} } new Local("x"); }
}
@NullMarked class GenericCapture<T> {
 void m(@Nullable String captured,T text) { class Local { Local(T value){String copy=captured;} } new Local(text); }
}
@NullMarked class UnknownHost {
 void m() { @NullMarked class Hidden { @Nullable Hidden self; } new Hidden(); }
}
@NullMarked class Damage {
 @Nullable String field; @Nullable String[] array; int primitive;
 Damage() {} void empty() {} void take(@Nullable String x,int n) {} @Nullable String give(){return null;}
}
@NullMarked class PositionsMore {
 void elements(@Nullable String... args) {} void root(String @Nullable ... args) {}
 void receiver(@Nullable PositionsMore this) {}
 class Inner { Inner(PositionsMore PositionsMore.this,@Nullable String value){} }
 <T extends @Nullable Object & Comparable<T>> void bounds(T value){}
}
@NullUnmarked class UnmarkedVariables<T> { @NullMarked class Inner {T value;} }
@NullMarked class MarkedVariables<T> { @NullUnmarked class Inner {T value;} }
