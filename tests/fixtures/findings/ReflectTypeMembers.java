import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.lang.reflect.TypeVariable;

/** Calls each member the reflect type interfaces leave out. */
public class ReflectTypeMembers {
    @interface Mark {}

    static void onMethod(Method method) {
        System.out.println(method.getAnnotation(Mark.class));
    }

    static void onField(Field field) {
        System.out.println(field.getDeclaredAnnotations().length);
    }

    static void variables(TypeVariable<?> variable) {
        System.out.println(variable.getAnnotatedBounds().length);
    }

    public static void main(String[] args) {
        onMethod(null);
        onField(null);
        variables(null);
    }
}
