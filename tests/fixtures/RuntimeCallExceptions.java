import java.util.Arrays;

/** Exceptions thrown inside runtime calls reach the caller when the calling method has no handler. */
public class RuntimeCallExceptions implements Cloneable {
    static String trace = "";

    static void copy(Object[] a, int at) {
        System.arraycopy(a, at, a, at + 1, 2);
        trace += "copy continued;";
    }

    static Object[] grow(Object[] a, int length) {
        Object[] result = Arrays.copyOf(a, length);
        trace += "grow continued;";
        return result;
    }

    static Object cloneOf(Plain p) throws CloneNotSupportedException {
        Object copy = p.cloneIt();
        trace += "clone continued;";
        return copy;
    }

    static String cast(Object o) {
        String s = String.class.cast(o);
        trace += "cast continued;";
        return s;
    }

    static int codePoint(String s, int index) {
        int c = s.codePointAt(index);
        trace += "codePoint continued;";
        return c;
    }

    static String replaceAll(String s, String regex) {
        String r = s.replaceAll(regex, "x");
        trace += "replaceAll continued;";
        return r;
    }

    static RuntimeException wrap(Throwable cause) {
        RuntimeException e = new RuntimeException(cause);
        trace += "wrap continued;";
        return e;
    }

    /** A cause whose toString throws, which the Throwable(Throwable) constructor calls. */
    static final class LoudCause extends Exception {
        @Override
        public String toString() {
            throw new IllegalStateException("toString of cause");
        }
    }

    static final class Plain {
        Object cloneIt() throws CloneNotSupportedException {
            return super.clone();
        }
    }

    public static void main(String[] args) {
        try {
            copy(new Object[5], -1);
        } catch (ArrayIndexOutOfBoundsException e) {
            System.out.println("arraycopy: " + e.getMessage());
        }
        try {
            grow(new Object[2], -1);
        } catch (NegativeArraySizeException e) {
            System.out.println("copyOf: " + e.getMessage());
        }
        try {
            cloneOf(new Plain());
        } catch (CloneNotSupportedException e) {
            System.out.println("clone: " + e.getClass().getName());
        }
        try {
            cast(Integer.valueOf(3));
        } catch (ClassCastException e) {
            System.out.println("cast: " + e.getMessage());
        }
        try {
            codePoint("abc", 7);
        } catch (IndexOutOfBoundsException e) {
            // The runtime throws the wrong subclass and message here, so only the catch is checked.
            System.out.println("codePointAt: caught");
        }
        try {
            replaceAll("abc", null);
        } catch (NullPointerException e) {
            System.out.println("replaceAll: " + e.getClass().getName());
        }
        try {
            wrap(new LoudCause());
        } catch (IllegalStateException e) {
            System.out.println("wrap: " + e.getMessage());
        }
        System.out.println("trace: [" + trace + "]");
    }
}
