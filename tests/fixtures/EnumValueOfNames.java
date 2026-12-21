enum TopColor { RED }

/** The Enum.valueOf failure message names the enum by its canonical name. */
public class EnumValueOfNames {
    enum Inner { A }
    static class Holder { enum Deep { B } }
    interface Shape { }
    enum Kind implements Shape { CIRCLE { }, SQUARE }

    static void tryIt(String label, Runnable r) {
        try { r.run(); System.out.println(label + ": ok"); }
        catch (RuntimeException e) { System.out.println(label + ": " + e.getClass().getName() + ": " + e.getMessage()); }
    }

    public static void main(String[] args) {
        String bad = args.length > 0 ? args[0] : "NOPE";
        tryIt("top", () -> TopColor.valueOf(bad));
        tryIt("inner", () -> Inner.valueOf(bad));
        tryIt("deep", () -> Holder.Deep.valueOf(bad));
        tryIt("kind", () -> Kind.valueOf(bad));
        tryIt("Enum.valueOf", () -> Enum.valueOf(Inner.class, bad));
        tryIt("body constant class", () -> Enum.valueOf(Kind.class, bad));
        tryIt("null name", () -> Inner.valueOf(null));
        tryIt("Enum.valueOf null", () -> Enum.valueOf(TopColor.class, null));
        tryIt("lowercase", () -> Inner.valueOf("a"));
        enum Local { L }
        tryIt("local", () -> Local.valueOf(bad));
        System.out.println(Kind.valueOf("CIRCLE") + " " + Kind.CIRCLE.getDeclaringClass().getName());
    }
}
