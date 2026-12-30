import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A type variable is one object wherever it is met, in a program that never asks what declares
 * it.
 */
public class TypeVariableIdentity {
    static class Box<T> {}
    interface Holds<T> {}

    static class Outer<O> {
        class Inner<N> {}

        class In extends Box<Outer<O>.Inner<O>> {}

        class Deeper {
            class Down extends Box<O> {}
        }
    }

    static class Own<A, B extends A, C extends List<A>, D extends List<? extends A>,
            E extends List<? super A>, F extends List<A[][]>, G extends Outer<A>.Inner<A>>
            extends Box<A> implements Holds<List<B>> {}

    static <T, U extends T> List<Object> local() {
        class First extends Box<T> implements Holds<U> {}
        class Second<X extends T> extends Box<List<? extends T>> {}
        return List.of(new First(), new Second<>());
    }

    static Type argument(Type type) {
        return ((ParameterizedType) type).getActualTypeArguments()[0];
    }

    static Type firstBound(TypeVariable<?> variable) {
        return argument(variable.getBounds()[0]);
    }

    static void same(String what, Object one, Object other) {
        System.out.println(what + " " + one + " " + (one == other) + " " + one.equals(other));
    }

    public static void main(String[] args) {
        // The routes first, so that the list is asked for after its variables were met.
        Type early = argument(Own.class.getGenericSuperclass());
        TypeVariable<?>[] p = Own.class.getTypeParameters();
        same("superclass before the list", p[0], early);
        same("interface", p[1], argument(argument(Own.class.getGenericInterfaces()[0])));
        same("bound", p[0], p[1].getBounds()[0]);
        same("argument of a bound", p[0], firstBound(p[2]));
        same("upper bound", p[0], ((WildcardType) firstBound(p[3])).getUpperBounds()[0]);
        same("lower bound", p[0], ((WildcardType) firstBound(p[4])).getLowerBounds()[0]);
        Type array = ((GenericArrayType) firstBound(p[5])).getGenericComponentType();
        same("array component", p[0], ((GenericArrayType) array).getGenericComponentType());
        same("owner's argument", p[0], argument(((ParameterizedType) p[6].getBounds()[0]).getOwnerType()));
        same("bound asked twice", p[1].getBounds()[0], p[1].getBounds()[0]);
        same("list asked twice", p[0], Own.class.getTypeParameters()[0]);

        TypeVariable<?> o = Outer.class.getTypeParameters()[0];
        Type owned = argument(Outer.In.class.getGenericSuperclass());
        same("enclosing class", o, argument(owned));
        same("enclosing class's owner", o, argument(((ParameterizedType) owned).getOwnerType()));
        same("two levels out", o, argument(Outer.Deeper.Down.class.getGenericSuperclass()));

        List<Object> made = local();
        Type first = argument(made.get(0).getClass().getGenericSuperclass());
        TypeVariable<?> x = made.get(1).getClass().getTypeParameters()[0];
        same("method variable, two classes", first, x.getBounds()[0]);
        same("method variable, wildcard", first,
                ((WildcardType) argument(argument(made.get(1).getClass().getGenericSuperclass())))
                        .getUpperBounds()[0]);
        same("method variable, two objects", first, argument(local().get(0).getClass().getGenericSuperclass()));

        Map<Type, String> names = new IdentityHashMap<>();
        for (TypeVariable<?> variable : p) {
            names.put(variable, variable.getName());
        }
        System.out.println(names.get(early) + " " + names.get(p[1].getBounds()[0]) + " " + names.get(first));
    }
}
