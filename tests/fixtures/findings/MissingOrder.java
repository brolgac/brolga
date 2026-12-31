import java.util.function.*;
class GoneA extends RuntimeException {}
class GoneB extends RuntimeException {}
class GoneC extends RuntimeException {}
interface GoneX {}
interface GoneY {}
interface GoneZ {}
class GoneOwner { static GoneA run(GoneB b) { return null; } }
class BadTarget {
    static GoneB missing() { return null; }
    static void bad() { try { System.out.println(); } catch (GoneA e) {} }
}
class Live {
    static GoneA run(GoneB b) { return null; }
    static GoneA two(GoneC c, GoneB b) { return null; }
}
interface Typed { GoneA apply(GoneB b); }
class Orphan extends GoneA implements GoneY, GoneX {}
class Both extends GoneA implements GoneZ {}
class Many implements GoneZ, GoneY, GoneX {}
class Two implements GoneY, GoneX {}
class Catch2 {
    void m() { try { System.out.println(); } catch (GoneB e) {} catch (GoneA e) {} }
}
class Catch3 {
    void m() { try { System.out.println(); } catch (GoneC | GoneB | GoneA e) {} }
}
public class MissingOrder {
    static void t(String label, Runnable r) {
        try { r.run(); System.out.println(label + " ok"); }
        catch (Throwable e) { System.out.println(label + " " + e); }
    }
    static void several(boolean first, boolean second) {
        if (first) new GoneB();
        if (second) new GoneC();
        new GoneA();
    }
    static int pair(Object o) {
        return switch (o) { case GoneB b -> 1; case GoneA a -> 2; default -> 0; };
    }
    static int triple(Object o) {
        return switch (o) { case GoneC c -> 1; case GoneB b -> 2; case GoneA a -> 3; default -> 0; };
    }
    public static void main(String[] a) {
        t("pair", () -> pair(new Object()));
        t("triple", () -> triple(new Object()));
        t("first", () -> several(true, true));
        t("second", () -> several(false, true));
        t("third", () -> several(false, false));
        t("two", () -> new Two());
        t("many", () -> new Many());
        t("both", () -> new Both());
        t("orphan", () -> new Orphan());
        t("catch2", () -> new Catch2());
        t("catch3", () -> new Catch3());
        t("handle", () -> { Supplier<Object> f = BadTarget::missing; });
        t("typed", () -> { Typed f = GoneOwner::run; });
        t("ref2", () -> { Function<GoneB, GoneA> f = Live::run; });
        t("ref3", () -> { Function<GoneB, GoneA> f = GoneOwner::run; });
        t("ref3live", () -> { BiFunction<GoneC, GoneB, GoneA> f = Live::two; });
        t("lambda2", () -> { Function<GoneB, GoneA> f = b -> null; });
        t("lambda3", () -> { BiFunction<GoneC, GoneB, GoneA> f = (c, b) -> null; });
    }
}
