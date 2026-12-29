import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public class OptJSpecifyNullness {
    static final class Holder {
        final int value;
        final String tag;

        Holder(int value, String tag) {
            this.value = value;
            this.tag = tag;
        }

        int valueViaThis() {
            return this.value;
        }
    }

    interface Producer {
        String produce();
    }

    static final class GoodProducer implements Producer {
        @Override
        public String produce() {
            return "ok";
        }
    }

    @NullUnmarked
    static final class NullProducer implements Producer {
        @Override
        public String produce() {
            return null;
        }
    }

    static final class Box {
        String text;

        Box(String text) {
            this.text = text;
        }
    }

    static int sumNonNull(Holder a, Holder b) {
        return a.value + b.value + a.tag.length() + b.tag.length();
    }

    // This body deliberately dereferences null to check runtime and optimizer behavior.
    @NullUnmarked
    static int sumNullable(@Nullable Holder a, Holder b) {
        return a.value + b.value;
    }

    static int safeNullable(@Nullable Holder a, Holder b) {
        if (a == null) {
            return b.value;
        }
        return a.value + b.value;
    }

    static int boundaryTarget(Holder h) {
        return h.value;
    }

    static int boundaryWrapper(Holder h) {
        return boundaryInner(h);
    }

    static int boundaryInner(Holder h) {
        return h.value;
    }

    @NullUnmarked
    static int callBoundaryFromUnmarked(Holder h) {
        return boundaryTarget(h);
    }

    @NullUnmarked
    static int callWrapperFromUnmarked(Holder h) {
        return boundaryWrapper(h);
    }

    static int callProducer(Producer p) {
        return p.produce().length();
    }

    @NullUnmarked
    static void clearBox(Box b) {
        b.text = null;
    }

    static int readBox(Box b) {
        return b.text.length();
    }

    @NullUnmarked
    static Holder unmarkedNullHolder() {
        return null;
    }

    public static void main(String[] args) {
        Holder h1 = new Holder(10, "abc");
        Holder h2 = new Holder(25, "defg");
        System.out.println(h1.valueViaThis());
        System.out.println(sumNonNull(h1, h2));
        System.out.println(sumNullable(h1, h2));
        System.out.println(safeNullable(null, h2));
        System.out.println(safeNullable(h1, h2));

        // Verify @Nullable parameter still throws NPE when dereferenced without a null check.
        try {
            System.out.println(sumNullable(null, h2));
        } catch (NullPointerException ex) {
            System.out.println("caught-nullable-npe");
        }

        // Verify unmarked callers crossing into @NullMarked targets still throw NPE (no SIGSEGV).
        try {
            System.out.println(callBoundaryFromUnmarked(null));
        } catch (NullPointerException ex) {
            System.out.println("caught-unmarked-boundary-npe");
        }
        try {
            System.out.println(callWrapperFromUnmarked(null));
        } catch (NullPointerException ex) {
            System.out.println("caught-unmarked-wrapper-npe");
        }

        // Verify virtual/interface return from an unmarked implementation throws NPE.
        System.out.println(callProducer(new GoodProducer()));
        try {
            System.out.println(callProducer(new NullProducer()));
        } catch (NullPointerException ex) {
            System.out.println("caught-virtual-return-npe");
        }

        // Verify null written to a @NullMarked field throws NPE on dereference.
        Box box = new Box("hi");
        System.out.println(readBox(box));
        clearBox(box);
        try {
            System.out.println(readBox(box));
        } catch (NullPointerException ex) {
            System.out.println("caught-marked-field-npe");
        }

        // Verify a @NullMarked caller passing an unmarked null return throws NPE.
        try {
            System.out.println(sumNonNull(unmarkedNullHolder(), h2));
        } catch (NullPointerException ex) {
            System.out.println("caught-unmarked-return-arg-npe");
        }
    }
}
