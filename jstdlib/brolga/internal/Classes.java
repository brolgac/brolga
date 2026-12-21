package brolga.internal;

/**
 * The static methods that implement {@code Class.getSimpleName} and
 * {@code Class.getCanonicalName}. A program carries each class's declared names only when it
 * compiles one of them.
 */
public final class Classes {
    private Classes() {
    }

    /** The simple name of a class that is not an array: its declared name, empty if anonymous. */
    private static native String declaredSimpleName(Class<?> cls);

    /** The canonical name of a class that is not an array, or null if it has none. */
    private static native String declaredCanonicalName(Class<?> cls);

    /** {@code cls.getSimpleName()}: an array's is its element's followed by {@code []} per rank. */
    public static String getSimpleName(Class<?> cls) {
        Class<?> element = cls;
        int rank = 0;
        for (Class<?> next = element.getComponentType(); next != null;
                next = element.getComponentType()) {
            element = next;
            rank++;
        }
        return withRank(declaredSimpleName(element), rank);
    }

    /** {@code cls.getCanonicalName()}: null when the class or its element class has none. */
    public static String getCanonicalName(Class<?> cls) {
        Class<?> element = cls;
        int rank = 0;
        for (Class<?> next = element.getComponentType(); next != null;
                next = element.getComponentType()) {
            element = next;
            rank++;
        }
        String canonical = declaredCanonicalName(element);
        return canonical == null ? null : withRank(canonical, rank);
    }

    private static String withRank(String name, int rank) {
        if (rank == 0) {
            return name;
        }
        StringBuilder text = new StringBuilder(name);
        for (int i = 0; i < rank; i++) {
            text.append("[]");
        }
        return text.toString();
    }
}
