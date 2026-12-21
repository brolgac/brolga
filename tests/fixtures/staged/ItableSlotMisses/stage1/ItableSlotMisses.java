// Interface calls whose receiver's itable has another interface, a hole or no entry where the
// called interface would be. Stage 2 recompiles `Shared` to implement only `SlotB`, `Short` to
// implement only `SlotC` and `Gone` to implement nothing, so each call below on them must throw
// `IncompatibleClassChangeError` as on the JVM. `SlotA` and `SlotB` never share an itable, so
// they share a slot; `SlotD` sits after `SlotC`, past the end of `Short`'s table; no itable holds
// `SlotE`.
public class ItableSlotMisses {
    interface Case {
        Object run();
    }

    static void report(String name, Case body) {
        try {
            System.out.println(name + ": " + body.run());
        } catch (NullPointerException e) {
            System.out.println(name + " threw NullPointerException");
        } catch (Throwable e) {
            System.out.println(name + " threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static SlotA shared() {
        return new Shared();
    }

    static SlotD shortTable() {
        return new Short();
    }

    static SlotE gone() {
        return new Gone();
    }

    static SlotA none() {
        return null;
    }

    static String calls(SlotA[] receivers) {
        StringBuilder out = new StringBuilder();
        for (int round = 0; round < 3; round++) {
            for (SlotA r : receivers) {
                out.append(r.a()).append(' ');
            }
        }
        return out.toString().trim();
    }

    static String wide(Object o) {
        StringBuilder out = new StringBuilder();
        if (o instanceof Many1 m) {
            out.append(m.m1()).append(' ');
        }
        if (o instanceof Many2 m) {
            out.append(m.m2()).append(' ');
        }
        if (o instanceof Many3 m) {
            out.append(m.m3()).append(' ');
        }
        if (o instanceof Many4 m) {
            out.append(m.m4()).append(' ');
        }
        if (o instanceof Many5 m) {
            out.append(m.m5());
        }
        return out.toString().trim();
    }

    public static void main(String[] args) {
        report("implementers", () -> calls(new SlotA[] {new AOne(), new ATwo()}));
        report("c and d", () -> {
            SlotC[] cs = {new CD(), new COnly1(), new COnly2(), new Short()};
            StringBuilder out = new StringBuilder();
            for (SlotC c : cs) {
                out.append(c.c()).append(' ');
            }
            SlotD d = new CD();
            return out.append(d.d()).toString();
        });
        report("b", () -> {
            SlotB b = new BOne();
            return b.b();
        });
        report("wide", () -> wide(new Wide()));
        report("narrow", () -> wide(new Narrow()) + " " + wide(new Narrower()));
        report("another interface in the slot", () -> shared().a());
        report("another interface in the slot, in a loop", () -> {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                SlotA a = i < 3 ? new AOne() : shared();
                out.append(a.a()).append(' ');
            }
            return out.toString();
        });
        report("table too short", () -> shortTable().d());
        report("no table holds the interface", () -> gone().e());
        report("null receiver", () -> none().a());
        for (int i = 0; i < 2; i++) {
            try {
                System.out.println(shared().a());
            } catch (IncompatibleClassChangeError e) {
                System.out.println("caught " + i);
            }
        }
    }
}
