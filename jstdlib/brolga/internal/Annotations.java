package brolga.internal;

import java.lang.annotation.Annotation;
import java.lang.annotation.AnnotationFormatError;
import java.lang.annotation.Repeatable;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Objects;

/** Declaration order comes from RuntimeVisibleAnnotations (JVMS 4.7.16). */
public final class Annotations {
    private Annotations() {}

    /** Generated separately from the value so installing a factory reads no enum field. */
    public abstract static class Factory {
        private Class<?> type;
        private volatile Annotation cached;

        public abstract Annotation create();

        protected Annotation[] unpack(Annotation container) {
            throw new AssertionError();
        }

        final Annotation read() {
            Annotation value = cached;
            if (value != null) return value;
            Annotation made = create();
            synchronized (this) {
                if (cached == null) cached = made;
                return cached;
            }
        }
    }

    /** Built in class file order and published by class initialization. */
    private static final class Declarations {
        Factory[] entries = new Factory[1];
        int size;

        void add(Factory factory) {
            if (size == entries.length) entries = Arrays.copyOf(entries, size * 2);
            entries[size++] = factory;
        }
    }

    private static final IdentityHashMap<Class<?>, Declarations> DECLARED = new IdentityHashMap<>();
    private static final HashMap<Class<?>, Boolean> INHERITED = new HashMap<>();
    private static final HashMap<Class<?>, Class<?>> CONTAINERS = new HashMap<>();

    static {
        AnnotationTable.install();
    }

    /** Called by the generated table, in class file order. */
    public static void add(Class<?> owner, Class<?> type, boolean inherited,
            Class<?> repeated, boolean repeatedInherited, Factory factory) {
        Declarations declarations = DECLARED.get(owner);
        if (declarations == null) {
            declarations = new Declarations();
            DECLARED.put(owner, declarations);
        }
        factory.type = type;
        declarations.add(factory);
        if (inherited) INHERITED.put(type, true);
        if (repeated != null) {
            CONTAINERS.put(repeated, type);
            if (repeatedInherited) INHERITED.put(repeated, true);
        }
    }

    private static Factory lookup(Class<?> owner, Class<?> type) {
        Objects.requireNonNull(type);
        Declarations declarations = DECLARED.get(owner);
        if (declarations == null) return null;
        for (int i = 0; i < declarations.size; i++) {
            Factory entry = declarations.entries[i];
            if (entry.type == type) return entry;
        }
        return null;
    }

    public static <A extends Annotation> A getDeclaredAnnotation(Class<?> owner, Class<A> type) {
        Factory entry = lookup(owner, type);
        return entry == null ? null : type.cast(entry.read());
    }

    /** AnnotatedElement's definition of present, including only superclasses. */
    public static <A extends Annotation> A getAnnotation(Class<?> owner, Class<A> type) {
        A value = getDeclaredAnnotation(owner, type);
        if (value == null && !INHERITED.isEmpty() && INHERITED.containsKey(type)) {
            for (Class<?> parent = owner.getSuperclass(); parent != null; parent = parent.getSuperclass()) {
                value = getDeclaredAnnotation(parent, type);
                if (value != null) break;
            }
        }
        return value;
    }

    public static boolean isAnnotationPresent(Class<?> owner, Class<? extends Annotation> type) {
        return getAnnotation(owner, type) != null;
    }

    public static Annotation[] getDeclaredAnnotations(Class<?> owner) {
        Declarations declarations = DECLARED.get(owner);
        if (declarations == null) return new Annotation[0];
        Annotation[] result = new Annotation[declarations.size];
        for (int i = 0; i < declarations.size; i++) result[i] = declarations.entries[i].read();
        return result;
    }

    public static Annotation[] getAnnotations(Class<?> owner) {
        ArrayList<Class<?>> chain = new ArrayList<>();
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) chain.add(c);
        LinkedHashMap<Class<?>, Annotation> result = new LinkedHashMap<>();
        for (int i = chain.size() - 1; i >= 0; i--) {
            for (Annotation value : getDeclaredAnnotations(chain.get(i))) {
                Class<?> type = value.annotationType();
                if (i == 0 || INHERITED.containsKey(type)) result.put(type, value);
            }
        }
        return result.values().toArray(new Annotation[result.size()]);
    }

    /** Replace a container in place, in its value order (AnnotatedElement). */
    public static <A extends Annotation> A[] getDeclaredAnnotationsByType(Class<?> owner, Class<A> type) {
        Objects.requireNonNull(type);
        ArrayList<A> found = new ArrayList<>();
        Declarations declarations = DECLARED.get(owner);
        if (declarations != null) {
            Class<?> container = CONTAINERS.get(type);
            for (int i = 0; i < declarations.size; i++) {
                Factory entry = declarations.entries[i];
                if (entry.type == type) {
                    found.add(type.cast(entry.read()));
                } else if (entry.type == container) {
                    AnnotationValue wrapper = (AnnotationValue) entry.read();
                    for (Annotation a : wrapper.contents()) found.add(type.cast(a));
                }
            }
        }
        @SuppressWarnings("unchecked")
        A[] result = (A[]) Array.newInstance(type, found.size());
        return found.toArray(result);
    }

    /** The default for a program's own implementation of AnnotatedElement. */
    public static <A extends Annotation> A[] declaredByType(AnnotatedElement element, Class<A> type) {
        Objects.requireNonNull(type);
        ArrayList<A> found = new ArrayList<>();
        // The type's @Repeatable supplies the reader even for a hand-written container.
        Factory reader = lookup(type, Repeatable.class);
        Class<?> container = reader == null ? null : ((Repeatable) reader.read()).value();
        for (Annotation a : element.getDeclaredAnnotations()) {
            if (a.annotationType() == type) {
                found.add(type.cast(a));
            } else if (reader != null && a.annotationType() == container) {
                // CustomElement probe: a failing reader or a null entry invalidates the container.
                Annotation[] items;
                try {
                    items = reader.unpack(a);
                } catch (Throwable cause) {
                    throw new AnnotationFormatError(a + " is an invalid container for repeating annotations", cause);
                }
                for (Annotation item : items) {
                    if (item == null) throw new AnnotationFormatError(
                            a + " is an invalid container for repeating annotations of type: " + type);
                    found.add(type.cast(item));
                }
            }
        }
        @SuppressWarnings("unchecked")
        A[] result = (A[]) Array.newInstance(type, found.size());
        return found.toArray(result);
    }

    /** Association stops at the first nonempty level, even for a repeated annotation. */
    public static <A extends Annotation> A[] getAnnotationsByType(Class<?> owner, Class<A> type) {
        A[] values = getDeclaredAnnotationsByType(owner, type);
        if (values.length == 0 && INHERITED.containsKey(type)) {
            for (Class<?> parent = owner.getSuperclass(); parent != null; parent = parent.getSuperclass()) {
                values = getDeclaredAnnotationsByType(parent, type);
                if (values.length != 0) break;
            }
        }
        return values;
    }
}
