package brolga.internal;

import java.io.Serializable;
import java.lang.annotation.Annotation;
import java.lang.annotation.AnnotationTypeMismatchException;
import java.lang.annotation.IncompleteAnnotationException;
import java.lang.reflect.Method;
import java.lang.reflect.TypeVariable;
import java.util.Arrays;

/** A generated subclass supplies typed accessors and reads the other operand through its interface. */
public abstract class AnnotationValue implements Annotation, Serializable {
    private final Class<? extends Annotation> type;
    private final String[] names;
    private final Object[] values;

    protected AnnotationValue(Class<? extends Annotation> type, String[] names, Object[] values) {
        this.type = type;
        this.names = names;
        this.values = values;
    }

    @Override
    public final Class<? extends Annotation> annotationType() {
        return type;
    }

    protected final Object element(int index) {
        Object value = values[index];
        if (value instanceof RuntimeException error) throw error;
        return value;
    }

    /** AnnotatedElement specifies the failures at element access after binary changes. */
    public static RuntimeException incomplete(Class<? extends Annotation> type, String name) {
        return new IncompleteAnnotationException(type, name);
    }

    public static RuntimeException missing(String name) {
        return new TypeNotPresentException(name, new ClassNotFoundException(name));
    }

    public static RuntimeException unknown(Class<? extends Enum<?>> type, String name) {
        return new EnumConstantNotPresentException(type, name);
    }

    /** The scalar description printed by the version-skew probe AnnotationFaults. */
    public static String found(Object value) {
        return value.getClass().getName() + "[" + value + "]";
    }

    public static RuntimeException mismatch(Class<?> type, String name, Class<?> result, String found) {
        String signature = "public abstract " + result.getTypeName() + " " + type.getName() + "." + name + "()";
        Method method = Method.__jrtOf(type, name, signature, new TypeVariable<?>[0]);
        return new AnnotationTypeMismatchException(method, found);
    }

    final Annotation[] contents() {
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals("value")) return (Annotation[]) element(i);
        }
        throw new AssertionError();
    }

    protected abstract Object read(Object other, int index);

    @Override
    public final boolean equals(Object other) {
        if (other == this) return true;
        if (!type.isInstance(other)) return false;
        for (int i = 0; i < values.length; i++) {
            Object theirs;
            try {
                theirs = read(other, i);
            } catch (RuntimeException ex) {
                // A throwing implementation supplies no equal value (Forms.java).
                return false;
            }
            if (!sameValue(values[i], theirs)) return false;
        }
        return true;
    }

    /** Annotation.equals specifies Arrays.equals for each array type. */
    private static boolean sameValue(Object value, Object other) {
        if (value instanceof Object[] a) return other instanceof Object[] b && Arrays.equals(a, b);
        if (value instanceof boolean[] a) return other instanceof boolean[] b && Arrays.equals(a, b);
        if (value instanceof byte[] a) return other instanceof byte[] b && Arrays.equals(a, b);
        if (value instanceof char[] a) return other instanceof char[] b && Arrays.equals(a, b);
        if (value instanceof short[] a) return other instanceof short[] b && Arrays.equals(a, b);
        if (value instanceof int[] a) return other instanceof int[] b && Arrays.equals(a, b);
        if (value instanceof long[] a) return other instanceof long[] b && Arrays.equals(a, b);
        if (value instanceof float[] a) return other instanceof float[] b && Arrays.equals(a, b);
        if (value instanceof double[] a) return other instanceof double[] b && Arrays.equals(a, b);
        return value.equals(other);
    }

    /** Annotation.hashCode specifies the multiplier and the array and primitive hashes. */
    @Override
    public final int hashCode() {
        int sum = 0;
        for (int i = 0; i < names.length; i++) {
            sum += (127 * names[i].hashCode()) ^ valueHash(values[i]);
        }
        return sum;
    }

    private static int valueHash(Object value) {
        if (value instanceof Object[] a) return Arrays.hashCode(a);
        if (value instanceof boolean[] a) return Arrays.hashCode(a);
        if (value instanceof byte[] a) return Arrays.hashCode(a);
        if (value instanceof char[] a) return Arrays.hashCode(a);
        if (value instanceof short[] a) return Arrays.hashCode(a);
        if (value instanceof int[] a) return Arrays.hashCode(a);
        if (value instanceof long[] a) return Arrays.hashCode(a);
        if (value instanceof float[] a) return Arrays.hashCode(a);
        if (value instanceof double[] a) return Arrays.hashCode(a);
        return value.hashCode();
    }

    /** Forms.java probes the implementation-dependent spelling of annotation values. */
    private static String typeName(Class<?> cls) {
        String canonical = cls.getCanonicalName();
        return canonical == null ? cls.getTypeName() : canonical;
    }

    @Override
    public final String toString() {
        StringBuilder out = new StringBuilder("@").append(typeName(type)).append('(');
        for (int i = 0; i < values.length; i++) {
            if (i != 0) out.append(", ");
            if (values.length != 1 || !names[i].equals("value")) out.append(names[i]).append('=');
            append(out, values[i]);
        }
        return out.append(')').toString();
    }

    private static void hex(StringBuilder out, int bits, int digits) {
        String text = Integer.toHexString(bits);
        for (int i = text.length(); i < digits; i++) out.append('0');
        out.append(text);
    }

    private static void quote(StringBuilder out, String text, char delimiter) {
        out.append(delimiter);
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            switch (ch) {
                case '\t' -> out.append("\\t");
                case '\n' -> out.append("\\n");
                case '\b' -> out.append("\\b");
                case '\r' -> out.append("\\r");
                case '\f' -> out.append("\\f");
                default -> {
                    if (ch < ' ' || ch > '~') {
                        out.append("\\u");
                        hex(out, ch, 4);
                    } else {
                        if (ch == delimiter || ch == '\\') out.append('\\');
                        out.append(ch);
                    }
                }
            }
        }
        out.append(delimiter);
    }

    private static void append(StringBuilder out, Object value) {
        if (value.getClass().isArray()) {
            out.append('{');
            int size = java.lang.reflect.Array.getLength(value);
            for (int i = 0; i < size; i++) {
                if (i != 0) out.append(", ");
                append(out, java.lang.reflect.Array.get(value, i));
            }
            out.append('}');
        } else if (value instanceof Class<?> cls) {
            out.append(typeName(cls)).append(".class");
        } else if (value instanceof String s) {
            quote(out, s, '"');
        } else if (value instanceof Character) {
            quote(out, value.toString(), '\'');
        } else if (value instanceof Byte b) {
            out.append("(byte)0x");
            hex(out, Byte.toUnsignedInt(b), 2);
        } else if (value instanceof Long) {
            out.append(value).append('L');
        } else if (value instanceof Float f) {
            if (Float.isNaN(f)) out.append("0.0f/0.0f");
            else if (Float.isInfinite(f)) out.append(f < 0 ? "-1.0f/0.0f" : "1.0f/0.0f");
            else out.append(f).append('f');
        } else if (value instanceof Double d && !Double.isFinite(d)) {
            if (Double.isNaN(d)) out.append("0.0/0.0");
            else out.append(d < 0 ? "-1.0/0.0" : "1.0/0.0");
        } else {
            out.append(value);
        }
    }
}
