// Built-in exception constructors and their messages, which must match OpenJDK 25 exactly.

public class ExceptionConstructors {
    static class Quiet extends Exception {
        Quiet(String message, Throwable cause) {
            super(message, cause, false, false);
        }
    }

    static class QuietRuntime extends RuntimeException {
        QuietRuntime(String message) {
            super(message, null, true, false);
        }
    }

    static class SlotOutOfRange extends IndexOutOfBoundsException {
        SlotOutOfRange(int slot) {
            super(slot);
        }
    }

    static class FarOutOfRange extends IndexOutOfBoundsException {
        FarOutOfRange(long index) {
            super(index);
        }
    }

    static void show(Throwable t) {
        System.out.println(t.getClass().getName() + ": " + t.getMessage());
    }

    public static void main(String[] args) {
        show(new ArrayIndexOutOfBoundsException(5));
        show(new ArrayIndexOutOfBoundsException(-1));
        show(new IndexOutOfBoundsException(7));
        show(new IndexOutOfBoundsException(9_000_000_000L));
        show(new SlotOutOfRange(Integer.MIN_VALUE));
        show(new FarOutOfRange(Long.MAX_VALUE));

        IllegalStateException root = new IllegalStateException("root");
        Quiet quiet = new Quiet("quiet", root);
        show(quiet);
        System.out.println(quiet.getCause() == root);
        QuietRuntime quietRuntime = new QuietRuntime("loud");
        show(quietRuntime);
        System.out.println(quietRuntime.getCause() == null);

        try {
            throw new SlotOutOfRange(3);
        } catch (IndexOutOfBoundsException e) {
            show(e);
        }

        try {
            int[] negative = new int[-4];
            System.out.println(negative.length);
        } catch (NegativeArraySizeException e) {
            show(e);
        }
        try {
            String[] negative = new String[Integer.MIN_VALUE];
            System.out.println(negative.length);
        } catch (NegativeArraySizeException e) {
            show(e);
        }
    }
}
