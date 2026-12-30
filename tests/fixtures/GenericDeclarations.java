import java.lang.annotation.Annotation;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.GenericDeclaration;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public class GenericDeclarations<C> {
    abstract static class Token<T> {}
    interface Tag<T> {}

    static class Wide<A, B extends A> {}
    static class OnlyDeclares<Q> {
        Object token() {
            return new Token<Q>() {};
        }
    }
    static class Outer<T> {
        class Inner<T> {
            Object token() {
                return new Token<T>() {};
            }
        }
        class Plain {
            Object token() {
                return new Token<T>() {};
            }
        }
        <T> Object shadow() {
            return new Token<T>() {};
        }
        <U extends T> Object bounded() {
            class Local<W extends U> extends Token<W> {}
            return new Local<>();
        }
        Object lambda() {
            Supplier<Object> made = () -> new Token<T>() {};
            return made.get();
        }
        <V> Object local() {
            class Local<V> {
                Object token() {
                    return new Token<V>() {};
                }
                <V> Object again() {
                    return new Token<V>() {};
                }
                Object member() {
                    class Holder {
                        class Member extends Token<V> {}
                    }
                    return new Holder().new Member();
                }
            }
            Local<V> local = new Local<>();
            return List.of(local.token(), local.again(), local.member());
        }
    }

    static Object made;
    static Object initialized;
    Object field = new Token<C>() {};

    static {
        initialized = new Token<List<String>>() {};
    }

    <K> GenericDeclarations() {
        made = new Token<K>() {};
    }

    <K> GenericDeclarations(int first, K... rest) throws ReflectiveOperationException {
        made = new Token<K>() {};
    }

    private <P extends Number> GenericDeclarations(P only) {
        made = new Token<P>() {};
    }

    class Inside {
        <M> Inside(M ignored) {
            made = new Token<M>() {};
        }
    }

    enum Color {
        RED;

        <E> Color() {
            made = new Token<E>() {};
        }
    }

    interface Defaults {
        default <D> Object ofDefault() {
            return new Token<D>() {};
        }

        static <S> Object ofStatic() {
            return new Token<S>() {};
        }

        private <H> Object ofPrivate() {
            return new Token<H>() {};
        }

        default Object fromPrivate() {
            return ofPrivate();
        }
    }

    static <T, U extends Comparable<? super U>> List<Object> two() {
        class First extends Token<T> implements Tag<U> {}
        class Second extends Token<T> {}
        class Third<X extends T, Y extends List<? extends T>> extends Token<List<? super U[]>> {}
        return List.of(new First(), new Second(), new Third<>(), new First());
    }

    static <L> Object inLambda() {
        Supplier<Object> made = () -> new Token<L>() {};
        return made.get();
    }

    static class Base {}

    static class Prologue extends Base {
        <Q> Prologue(Q early) {
            made = new Token<Q>() {};
            super();
        }
    }

    /** A program's own variable, asked through the interface. */
    static final class Own implements TypeVariable<Class<?>> {
        @Override
        public Class<?> getGenericDeclaration() {
            return Own.class;
        }

        @Override
        public String getName() {
            return "C";
        }

        @Override
        public Type[] getBounds() {
            return new Type[] {Object.class};
        }

        @Override
        public <A extends Annotation> A getAnnotation(Class<A> type) {
            return null;
        }

        @Override
        public Annotation[] getAnnotations() {
            return new Annotation[0];
        }

        @Override
        public Annotation[] getDeclaredAnnotations() {
            return new Annotation[0];
        }

        @Override
        public AnnotatedType[] getAnnotatedBounds() {
            return null;
        }
    }

    static <T> Object labelled(Label one, Label[] row, Label[][] grid) {
        return new Token<T>() {};
    }

    public <K> GenericDeclarations(boolean marker, K value) {
        made = new Token<K>() {};
    }

    protected <K> GenericDeclarations(StringBuilder marker, K value) {
        made = new Token<K>() {};
    }

    static <T> Object overloaded() {
        return new Token<T>() {};
    }

    static <T> Object overloaded(int[][] grid, String... more) {
        return new Token<T>() {};
    }

    protected static final synchronized <T extends Number> List<T>[] modified(T[] a, Map.Entry<T, T> e)
            throws IllegalStateException, java.io.IOException {
        made = new Token<T>() {};
        return null;
    }

    private long counted;

    <T> long primitive(boolean z, byte b, char c, short s, int i, long j, float f, double d) {
        made = new Token<T>() {};
        return counted;
    }

    static <T> void nothing(T value) {
        made = new Token<T>() {};
    }

    public static <E extends Exception> void raising() throws E {
        made = new Token<E>() {};
    }

    static TypeVariable<?> argument(Object token) {
        Type type = token.getClass().getGenericSuperclass();
        return (TypeVariable<?>) ((ParameterizedType) type).getActualTypeArguments()[0];
    }

    /** Whether {@code variable} is the object that its declaration's list holds. */
    static boolean listed(TypeVariable<?> variable) {
        for (TypeVariable<?> one : variable.getGenericDeclaration().getTypeParameters()) {
            if (one == variable) {
                return true;
            }
        }
        return false;
    }

    static void show(String what, TypeVariable<?> variable) {
        GenericDeclaration declaration = variable.getGenericDeclaration();
        System.out.println(what + ": " + variable + " of " + declaration);
        System.out.println("  " + declaration.getClass().getName()
                + " same=" + (declaration == variable.getGenericDeclaration())
                + " lists=" + Arrays.asList(declaration.getTypeParameters()).contains(variable)
                + " listed=" + listed(variable)
                + " parameters=" + Arrays.toString(declaration.getTypeParameters()));
        if (declaration instanceof Executable executable) {
            Member member = executable;
            System.out.println("  " + member.getName() + " in " + member.getDeclaringClass().getName()
                    + " method=" + (executable instanceof Method)
                    + " constructor=" + (executable instanceof Constructor<?>)
                    + " hash=" + executable.hashCode() + " element=" + (executable instanceof AnnotatedElement));
        }
    }

    static void compare(String what, TypeVariable<?> one, TypeVariable<?> other) {
        GenericDeclaration first = one.getGenericDeclaration();
        GenericDeclaration second = other.getGenericDeclaration();
        System.out.println(what + " declarations " + (first == second) + " " + first.equals(second)
                + " variables " + one.equals(other) + " "
                // Equal variables have equal hash codes. No formula is documented for unequal ones.
                + (!one.equals(other) || one.hashCode() == other.hashCode()));
    }

    static void classes() {
        TypeVariable<?>[] wide = Wide.class.getTypeParameters();
        System.out.println("class " + (wide[0].getGenericDeclaration() == Wide.class)
                + " " + (wide[1].getGenericDeclaration() == Wide.class));
        show("bound of a class variable", (TypeVariable<?>) wide[1].getBounds()[0]);
        TypeVariable<?> only = argument(new OnlyDeclares<String>().token());
        show("only declares", only);
        GenericDeclaration owner = only.getGenericDeclaration();
        Class<?> ownerClass = (Class<?>) owner;
        System.out.println(ownerClass == OnlyDeclares.class);
        System.out.println(ownerClass.getGenericSuperclass() + " " + Arrays.toString(ownerClass.getGenericInterfaces()));
        show("library", Map.class.getTypeParameters()[1]);
        show("field", argument(new GenericDeclarations<String>().field));
    }

    static void scopes() throws Exception {
        Outer<String> outer = new Outer<>();
        show("inner class", argument(outer.new Inner<Integer>().token()));
        show("outer class", argument(outer.new Plain().token()));
        show("generic method", argument(outer.shadow()));
        Object bounded = outer.bounded();
        TypeVariable<?> w = bounded.getClass().getTypeParameters()[0];
        TypeVariable<?> u = (TypeVariable<?>) w.getBounds()[0];
        show("local class", w);
        show("method of its bound", u);
        show("class of that bound", (TypeVariable<?>) u.getBounds()[0]);
        show("lambda", argument(outer.lambda()));
        List<?> local = (List<?>) outer.local();
        show("local class in a method", argument(local.get(0)));
        show("method of a local class", argument(local.get(1)));
        show("member of a local class", argument(local.get(2)));
        compare("local and its method", argument(local.get(0)), argument(local.get(1)));
        compare("two ways to a local class", argument(local.get(0)), argument(local.get(2)));
    }

    static void constructors() throws Exception {
        new GenericDeclarations<>();
        show("constructor", argument(made));
        new GenericDeclarations<>(1, "a");
        show("varargs constructor", argument(made));
        new GenericDeclarations<>(Integer.valueOf(3));
        show("private constructor", argument(made));
        new GenericDeclarations<>().new Inside("m");
        show("member class constructor", argument(made));
        new GenericDeclarations<>(true, "k");
        show("public constructor", argument(made));
        new GenericDeclarations<>(new StringBuilder(), "k");
        show("protected constructor", argument(made));
        Color red = Color.RED;
        show("enum constructor", argument(made));
        System.out.println(initialized.getClass().getGenericSuperclass() + " " + red);
    }

    static void methods() throws Exception {
        Defaults defaults = new Defaults() {};
        show("default", argument(defaults.ofDefault()));
        show("static in an interface", argument(Defaults.ofStatic()));
        show("private in an interface", argument(defaults.fromPrivate()));
        show("lambda in a method", argument(inLambda()));
        new Prologue(1);
        show("constructor prologue", argument(made));
        show("parameters whose names begin with L", argument(labelled(null, null, null)));
        show("overload", argument(overloaded()));
        show("other overload", argument(overloaded(null)));
        compare("overloads", argument(overloaded()), argument(overloaded(null)));
        modified(null, null);
        show("modifiers", argument(made));
        new GenericDeclarations<>().primitive(true, (byte) 1, 'c', (short) 1, 1, 1L, 1f, 1d);
        show("primitives", argument(made));
        nothing(1);
        show("void", argument(made));
        GenericDeclarations.<RuntimeException>raising();
        show("throws a variable", argument(made));
    }

    static void identity() {
        List<Object> made = two();
        TypeVariable<?> first = argument(made.get(0));
        TypeVariable<?> fromInterface = (TypeVariable<?>) ((ParameterizedType)
                made.get(0).getClass().getGenericInterfaces()[0]).getActualTypeArguments()[0];
        compare("superclass and interface", first, fromInterface);
        compare("two classes", first, argument(made.get(1)));
        compare("two objects", first, argument(made.get(3)));
        TypeVariable<?>[] third = made.get(2).getClass().getTypeParameters();
        compare("superclass and bound", first, (TypeVariable<?>) third[0].getBounds()[0]);
        WildcardType wildcard = (WildcardType) ((ParameterizedType) third[1].getBounds()[0])
                .getActualTypeArguments()[0];
        compare("superclass and wildcard", first, (TypeVariable<?>) wildcard.getUpperBounds()[0]);
        GenericDeclaration method = first.getGenericDeclaration();
        TypeVariable<?>[] own = method.getTypeParameters();
        compare("its own list", first, own[0]);
        System.out.println(own[0] == method.getTypeParameters()[0]);
        System.out.println(own != method.getTypeParameters());
        System.out.println(Arrays.toString(own[1].getBounds()));
        compare("bound of a method variable", fromInterface, own[1]);
        compare("class and method", GenericDeclarations.class.getTypeParameters()[0], first);
        Map<GenericDeclaration, String> keys = new HashMap<>();
        keys.put(method, "method");
        keys.put(GenericDeclarations.class, "class");
        System.out.println(keys.get(argument(made.get(1)).getGenericDeclaration()) + " "
                + keys.get(GenericDeclarations.class.getTypeParameters()[0].getGenericDeclaration()));
        System.out.println(method.equals(null) + " " + method.equals("two"));
    }

    static void own() {
        TypeVariable<?> own = new Own();
        System.out.println(own.getGenericDeclaration());
        TypeVariable<?> real = GenericDeclarations.class.getTypeParameters()[0];
        System.out.println(real.equals(own));
    }

    static void describe(Class<?> type) {
        System.out.println(type.getName() + " " + type.getModifiers() + " " + type.getSuperclass().getName()
                + " " + Arrays.toString(type.getGenericInterfaces()) + " " + type.getGenericSuperclass()
                + " " + Arrays.toString(type.getTypeParameters()));
    }

    /** The JDK's constructor is protected, so a program's class may extend it. */
    static final class Accessible extends AccessibleObject {}

    static String kind(Object declaration) {
        return switch (declaration) {
            case Method m -> "method " + m.getName();
            case Constructor<?> c -> "constructor " + c.getName();
            case Executable e -> "executable " + e.getName();
            case AccessibleObject a -> "accessible";
            case Class<?> c -> "class " + c.getName();
            default -> "other";
        };
    }

    /** What the new classes and their arrays are instances of. */
    static void types() {
        GenericDeclaration method = argument(overloaded()).getGenericDeclaration();
        Object[] values = {
            method, GenericDeclarations.class.getTypeParameters()[0].getGenericDeclaration(),
            new Accessible(), "text", new Method[0], new Executable[0], new Accessible[0],
            new Member[0], new Method[0][0]
        };
        for (Object value : values) {
            System.out.println(kind(value) + " " + (value instanceof AccessibleObject)
                    + (value instanceof Executable) + (value instanceof Member)
                    + " " + (value instanceof Method[]) + (value instanceof Executable[])
                    + (value instanceof AccessibleObject[]) + (value instanceof Member[])
                    + (value instanceof GenericDeclaration[]) + (value instanceof Object[][]));
        }
        AccessibleObject[] array = new Method[1];
        array[0] = (Method) method;
        System.out.println(array[0] == method);
        try {
            array[0] = new Accessible();
        } catch (ArrayStoreException e) {
            System.out.println(e.getMessage());
        }
        Member[] members = new Member[1];
        Type[] written = new Type[1];
        Object[][] stores = {
            {members, method}, {members, GenericDeclarations.class}, {members, "text"},
            {members, new Accessible()}, {written, GenericDeclarations.class}, {written, method},
            {written, "text"}, {new Executable[1], new Accessible()}, {new Method[1], "text"}
        };
        for (Object[] store : stores) {
            try {
                ((Object[]) store[0])[0] = store[1];
                System.out.println("stored");
            } catch (ArrayStoreException e) {
                System.out.println("ArrayStoreException " + e.getMessage());
            }
        }
        System.out.println(Method[].class.getSuperclass().getSimpleName()
                + " " + AccessibleObject[].class.isAssignableFrom(new Method[0].getClass()));
    }

    static void shapes() {
        GenericDeclaration method = argument(overloaded()).getGenericDeclaration();
        new GenericDeclarations<>();
        GenericDeclaration constructor = argument(made).getGenericDeclaration();
        describe(method.getClass());
        describe(constructor.getClass());
        describe(method.getClass().getSuperclass());
        describe(method.getClass().getSuperclass().getSuperclass());
        System.out.println(method instanceof Method m ? m.getName() + " " + m.getDeclaringClass() : "not a method");
        System.out.println(constructor instanceof Constructor<?> c
                ? c.getName() + " " + c.getDeclaringClass().getSimpleName()
                : "not a constructor");
    }

    public static void main(String[] args) throws Exception {
        classes();
        scopes();
        constructors();
        methods();
        identity();
        own();
        shapes();
        types();
    }
}

/** In the default package, so that its internal name is what a descriptor's `L` precedes. */
class Label {}
