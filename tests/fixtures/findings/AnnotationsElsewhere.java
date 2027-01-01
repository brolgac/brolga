import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.GenericDeclaration;
import java.lang.reflect.TypeVariable;

/** Reads annotations through an interface, from what is no class. */
public class AnnotationsElsewhere {
    static <U> Class<?> inMethod() {
        class Local<V extends U> {}
        return Local.class;
    }

    static class Made {
        final Class<?> local;

        <U> Made() {
            class Local<V extends U> {}
            local = Local.class;
        }
    }

    static TypeVariable<?> outer(Class<?> local) {
        return (TypeVariable<?>) local.getTypeParameters()[0].getBounds()[0];
    }

    public static void main(String[] args) {
        AnnotatedElement module = ModuleLayer.boot().findModule("java.base").get();
        System.out.println(module.getDeclaredAnnotations().length);
        System.out.println(outer(inMethod()).getAnnotations().length);
        GenericDeclaration method = outer(inMethod()).getGenericDeclaration();
        System.out.println(method.getAnnotation(Deprecated.class));
        GenericDeclaration constructor = outer(new Made().local).getGenericDeclaration();
        System.out.println(constructor.isAnnotationPresent(Deprecated.class));
    }
}
