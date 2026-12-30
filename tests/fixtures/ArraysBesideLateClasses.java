import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.GenericDeclaration;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.TypeVariable;

/**
 * Arrays are none of the interfaces that both a program's last class and `Method` implement. The test
 * takes the cast out of `name`, so that the call has to refuse them.
 */
public class ArraysBesideLateClasses {
    static class Base<T> {
    }

    static <V> Object declaration() {
        Class<?> local = new Base<V>() { }.getClass();
        ParameterizedType base = (ParameterizedType) local.getGenericSuperclass();
        return ((TypeVariable<?>) base.getActualTypeArguments()[0]).getGenericDeclaration();
    }

    static String name(Object o) {
        try {
            return ((Member) o).getName();
        } catch (ClassCastException | IncompatibleClassChangeError e) {
            return "no member";
        }
    }

    public static void main(String[] args) {
        Object[] all = {new zzzLast(), declaration(), new int[2], new long[1][2], new String[1], new zzzLast[1],
            new Member[1], new Method[1], new Object[0], "text", 7, new Object()};
        for (Object o : all) {
            System.out.println(name(o) + " " + (o instanceof Member) + " " + (o instanceof GenericDeclaration) + " "
                    + (o instanceof AnnotatedElement) + " " + (o instanceof Method) + " " + Member.class.isInstance(o));
        }
    }
}

/** Its name sorts after every library class's, so it has the highest id below the arrays'. */
final class zzzLast implements Member {
    @Override
    public Class<?> getDeclaringClass() {
        return zzzLast.class;
    }

    @Override
    public String getName() {
        return "last";
    }

    @Override
    public int getModifiers() {
        return 0;
    }

    @Override
    public boolean isSynthetic() {
        return false;
    }
}
