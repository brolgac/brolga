import java.lang.annotation.*;

public class AnnotationDynamic {
    @Retention(RetentionPolicy.RUNTIME) @interface Red {}
    @Retention(RetentionPolicy.RUNTIME) @interface Blue {}
    @Red static class Left {}
    @Blue static class Right {}

    static void query(Class<?> owner, Class<? extends Annotation> key) {
        System.out.println(owner.getAnnotation(key));
        System.out.println(owner.isAnnotationPresent(key));
        System.out.println(owner.getDeclaredAnnotation(key));
        System.out.println(owner.getAnnotationsByType(key).getClass().getComponentType() == key);
        System.out.println(owner.getDeclaredAnnotationsByType(key).length);
    }

    public static void main(String[] args) {
        Object[] owners = {new Left(), new Right()};
        for (int i = args.length; i < 4; i++) {
            Class<? extends Annotation> key = (i & 1) == 0 ? Red.class : Blue.class;
            query(owners[i / 2].getClass(), key);
        }
    }
}
