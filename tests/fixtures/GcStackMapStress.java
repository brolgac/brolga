class BoxedTag {
    final int id;
    final String label;
    final BoxedTag next;

    BoxedTag(int id, String label, BoxedTag next) {
        this.id = id;
        this.label = label;
        this.next = next;
    }

    @Override
    public String toString() {
        // Trigger GC inside a Rust -> Java callback (jrt_println_object -> toString).
        GcStackMapStress.churnGarbage(2500);
        System.gc();
        return label + "#" + id;
    }
}

public class GcStackMapStress {
    static void churnGarbage(int count) {
        for (int i = 0; i < count; i++) {
            int[] dead = new int[64];
            dead[0] = i;
        }
    }

    static long recursiveRootCheck(int depth, BoxedTag fromCaller) {
        BoxedTag local = new BoxedTag(depth * 10 + 1, "d" + depth, fromCaller);
        BoxedTag sibling = new BoxedTag(depth * 10 + 2, "s" + depth, null);
        if (depth == 0) {
            churnGarbage(4000);
            System.gc();
            return local.id + sibling.id + fromCaller.id;
        }
        long child = recursiveRootCheck(depth - 1, local);
        // Force another GC on the way back up while `local`, `sibling`, and `fromCaller` are live.
        if ((depth & 3) == 0) {
            churnGarbage(1000);
            System.gc();
        }
        return child + local.id + sibling.id + local.label.length() + sibling.label.length();
    }

    static long longAndRefSlotReuse(int n) {
        long acc = 0L;
        for (int i = 0; i < n; i++) {
            long bogusPtrBits = 0xDEAD_BEEF_CAFE_0000L + i;
            acc ^= bogusPtrBits;
        }
        BoxedTag kept = new BoxedTag(77, "kept", null);
        churnGarbage(3000);
        System.gc();
        return acc + kept.id + kept.label.length();
    }

    static int survivingRefAcrossCatch() {
        BoxedTag survivor = new BoxedTag(999, "survive", null);
        try {
            churnGarbage(3000);
            System.gc();
            throw new IllegalStateException("boom");
        } catch (IllegalStateException e) {
            churnGarbage(2000);
            System.gc();
            return survivor.id + survivor.label.length() + e.getMessage().length();
        }
    }

    public static void main(String[] args) {
        BoxedTag seed = new BoxedTag(7, "root", null);
        long rec = recursiveRootCheck(30, seed);
        System.out.println("rec=" + rec);

        // Exercises Java -> jrt_println_object -> BoxedTag.toString() -> GC -> back to Java.
        System.out.println(seed);
        System.out.println("seed_after=" + seed.id + ":" + seed.label);

        System.out.println("reuse=" + longAndRefSlotReuse(100));
        System.out.println("catch=" + survivingRefAcrossCatch());
    }
}
