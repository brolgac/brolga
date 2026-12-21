import java.util.ArrayList;
import java.util.List;

interface Tag {
    int tagCode();
}

class Base {
    int baseId;

    Base(int baseId) {
        this.baseId = baseId;
    }
}

class Mid extends Base implements Tag {
    int midVal;

    Mid(int baseId, int midVal) {
        super(baseId);
        this.midVal = midVal;
    }

    @Override
    public int tagCode() {
        return baseId * 10 + midVal;
    }
}

class Leaf extends Mid {
    int leafVal;

    Leaf(int baseId, int midVal, int leafVal) {
        super(baseId, midVal);
        this.leafVal = leafVal;
    }

    @Override
    public int tagCode() {
        return baseId * 100 + midVal * 10 + leafVal;
    }
}

class Sibling extends Base {
    int sibVal;

    Sibling(int baseId, int sibVal) {
        super(baseId);
        this.sibVal = sibVal;
    }
}

class TinyBox {
}

class SmallBox {
    int id;
    int checksum;

    SmallBox(int id, int checksum) {
        this.id = id;
        this.checksum = checksum;
    }
}

class MediumBox {
    int id;
    long a;
    long b;
    long uninitLong;
    SmallBox ref;
    SmallBox uninitRef;

    MediumBox(int id, long a, long b, SmallBox ref) {
        this.id = id;
        this.a = a;
        this.b = b;
        this.ref = ref;
    }
}

class WideBox {
    int id;
    SmallBox ref;
    SmallBox uninitRef;
    long w00, w01, w02, w03, w04, w05, w06, w07;
    long w08, w09, w10, w11, w12, w13, w14, w15;
    long w16, w17, w18, w19, w20, w21, w22, w23;
    long w24, w25, w26, w27, w28, w29, w30, w31;
    long w32, w33, w34, w35, w36, w37, w38, w39;
    long w40, w41, w42, w43;
    long uninitTail;

    WideBox(int id, SmallBox ref, long seed) {
        this.id = id;
        this.ref = ref;
        this.w00 = seed;
        this.w21 = seed ^ 0x55AA_55AA_55AA_55AAL;
        this.w43 = seed + 43L;
    }
}

public class InlineCastsAndAlloc {
    static void printInstanceOf(String label, Object o) {
        System.out.println(
            label
                + ":"
                + (o instanceof Object)
                + ","
                + (o instanceof Base)
                + ","
                + (o instanceof Mid)
                + ","
                + (o instanceof Leaf)
                + ","
                + (o instanceof Sibling)
                + ","
                + (o instanceof int[])
                + ","
                + (o instanceof String[])
                + ","
                + (o instanceof Tag)
        );
    }

    static int castUpAndDown(Object o) {
        Base b = (Base) o;
        Object back = b;
        Mid m = (Mid) back;
        Leaf l = (Leaf) m;
        Tag t = (Tag) back;
        return b.baseId + m.midVal + l.leafVal + t.tagCode();
    }

    static void exerciseCastsAndInstanceOf() {
        Object[] items = new Object[] {
            new Base(1),
            new Mid(2, 3),
            new Leaf(4, 5, 6),
            new Sibling(7, 8),
            new int[] { 10, 20, 30 },
            new String[] { "alpha", "beta" },
            null
        };
        String[] labels = new String[] {
            "base", "mid", "leaf", "sib", "intArr", "strArr", "null"
        };

        for (int i = 0; i < items.length; i++) {
            printInstanceOf(labels[i], items[i]);
        }

        // Valid casts up and down the 3-level hierarchy, plus array and interface casts.
        System.out.println("hierarchy=" + castUpAndDown(items[2]));
        Base midAsBase = (Base) items[1];
        Tag midAsTag = (Tag) items[1];
        System.out.println("mid=" + midAsBase.baseId + "," + midAsTag.tagCode());

        int[] intArr = (int[]) items[4];
        String[] strArr = (String[]) items[5];
        System.out.println("arrays=" + intArr.length + ":" + intArr[2] + ":" + strArr[1]);

        // Null casts against class, array, and interface targets must all succeed and yield null.
        Base nullBase = (Base) items[6];
        Mid nullMid = (Mid) items[6];
        Leaf nullLeaf = (Leaf) items[6];
        int[] nullInts = (int[]) items[6];
        String[] nullStrs = (String[]) items[6];
        Tag nullTag = (Tag) items[6];
        System.out.println(
            "nullCasts="
                + (nullBase == null)
                + ","
                + (nullMid == null)
                + ","
                + (nullLeaf == null)
                + ","
                + (nullInts == null)
                + ","
                + (nullStrs == null)
                + ","
                + (nullTag == null)
        );

        // Failing class cast (Mid -> Leaf) caught as ClassCastException while keeping a live ref.
        SmallBox survivor = new SmallBox(91, 901);
        try {
            Leaf bad = (Leaf) items[1];
            System.out.println("unexpected:" + bad.leafVal);
        } catch (ClassCastException e) {
            System.out.println("caught-mid-to-leaf:" + survivor.id + ":" + survivor.checksum);
        }

        // Failing sibling class cast (Sibling -> Mid).
        try {
            Mid bad = (Mid) items[3];
            System.out.println("unexpected:" + bad.midVal);
        } catch (ClassCastException e) {
            System.out.println("caught-sib-to-mid");
        }

        // Failing array casts (Base -> int[], int[] -> String[], String[] -> int[]).
        try {
            int[] bad = (int[]) items[0];
            System.out.println("unexpected:" + bad.length);
        } catch (ClassCastException e) {
            System.out.println("caught-base-to-intarr");
        }
        try {
            String[] bad = (String[]) items[4];
            System.out.println("unexpected:" + bad.length);
        } catch (ClassCastException e) {
            System.out.println("caught-intarr-to-strarr");
        }
        try {
            int[] bad = (int[]) items[5];
            System.out.println("unexpected:" + bad.length);
        } catch (ClassCastException e) {
            System.out.println("caught-strarr-to-intarr");
        }

        // Failing interface cast (Sibling -> Tag) right next to the class casts.
        try {
            Tag bad = (Tag) items[3];
            System.out.println("unexpected:" + bad.tagCode());
        } catch (ClassCastException e) {
            System.out.println("caught-sib-to-tag");
        }
    }

    static void exerciseAllocationLoop() {
        List<Object> kept = new ArrayList<>();
        int zeroErrors = 0;
        long churnAcc = 0L;

        // 7,000 iterations * ~568 bytes ~= 3.9 MB across 4 slab size classes (crossing the 1 MB
        // threshold multiple times) while verifying reused slots are completely zeroed.
        for (int i = 0; i < 7000; i++) {
            TinyBox tiny = new TinyBox();
            SmallBox small = new SmallBox(i, i * 31 + 7);
            MediumBox med = new MediumBox(i, i * 100L + 1L, i * 200L + 2L, small);
            WideBox wide = new WideBox(i, small, 0x1000_0000L + i);

            if (med.uninitLong != 0L || med.uninitRef != null) {
                zeroErrors++;
            }
            if (wide.uninitRef != null || wide.uninitTail != 0L || wide.w10 != 0L || wide.w35 != 0L) {
                zeroErrors++;
            }

            // Dirty uninitialized fields on short-lived objects so swept/reused slots contain
            // non-zero bytes if zeroing were ever skipped.
            if ((i & 63) == 0) {
                kept.add(tiny);
                kept.add(small);
                kept.add(med);
                kept.add(wide);
            } else {
                med.uninitLong = 0x1122_3344_5566_7788L;
                med.uninitRef = small;
                wide.uninitRef = small;
                wide.uninitTail = 0x7766_5544_3322_1100L;
                wide.w10 = 0xAAAA_BBBB_CCCC_DDDDL;
                wide.w35 = 0x1234_5678_9ABC_DEF0L;
                churnAcc += med.a + wide.w43 + (tiny != null ? 1L : 0L);
            }
        }

        long verifySum = 0L;
        int mismatches = 0;
        for (int idx = 0; idx < kept.size(); idx += 4) {
            int expectedI = (idx / 4) * 64;
            TinyBox tiny = (TinyBox) kept.get(idx);
            SmallBox small = (SmallBox) kept.get(idx + 1);
            MediumBox med = (MediumBox) kept.get(idx + 2);
            WideBox wide = (WideBox) kept.get(idx + 3);

            if (tiny == null) {
                mismatches++;
            }
            if (small.id != expectedI || small.checksum != expectedI * 31 + 7) {
                mismatches++;
            }
            if (med.id != expectedI
                || med.a != expectedI * 100L + 1L
                || med.b != expectedI * 200L + 2L
                || med.uninitLong != 0L
                || med.ref != small
                || med.uninitRef != null) {
                mismatches++;
            }
            long expectedSeed = 0x1000_0000L + expectedI;
            if (wide.id != expectedI
                || wide.ref != small
                || wide.uninitRef != null
                || wide.w00 != expectedSeed
                || wide.w10 != 0L
                || wide.w21 != (expectedSeed ^ 0x55AA_55AA_55AA_55AAL)
                || wide.w35 != 0L
                || wide.w43 != expectedSeed + 43L
                || wide.uninitTail != 0L) {
                mismatches++;
            }
            verifySum += small.checksum + med.a + wide.w43;
        }

        System.out.println(
            "alloc="
                + kept.size()
                + ",zeroErrors="
                + zeroErrors
                + ",mismatches="
                + mismatches
                + ",verifySum="
                + verifySum
                + ",churnAcc="
                + churnAcc
        );
    }

    public static void main(String[] args) {
        exerciseCastsAndInstanceOf();
        exerciseAllocationLoop();
    }
}
