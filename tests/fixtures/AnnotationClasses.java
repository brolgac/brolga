import java.lang.annotation.*;
import java.lang.reflect.AnnotatedElement;
import java.util.Arrays;

public class AnnotationClasses {
    @Retention(RetentionPolicy.RUNTIME) @interface Mark {}
    @interface Invisible {}
    @Retention(RetentionPolicy.SOURCE) @interface Removed {}
    @Mark @Invisible @Removed static class Ordinary {}
    @Mark interface Contract {}
    @Mark enum Choice { FIRST }
    @Mark record Pair(int x, int y) {}
    @Mark @interface Meta {}
    @Mark class Member {}

    static void ask(AnnotatedElement e) {
        Mark value = e.getAnnotation(Mark.class);
        System.out.println(e.isAnnotationPresent(Mark.class) + " " + (value != null)
            + " " + (value == e.getDeclaredAnnotation(Mark.class)));
        Annotation[] all = e.getAnnotations();
        if (all.length != 0) all[0] = null;
        System.out.println(Arrays.toString(e.getDeclaredAnnotations()));
        System.out.println(Arrays.toString(e.getAnnotations()));
        System.out.println(e.getAnnotationsByType(Mark.class).getClass() == Mark[].class);
        System.out.println(e.getDeclaredAnnotationsByType(Mark.class).length);
    }

    static void nullArgument(Runnable r) {
        try { r.run(); }
        catch (NullPointerException ex) { System.out.println(ex.getClass().getName()); }
    }

    public static void main(String[] args) {
        @Mark class Local {}
        Object anonymous = new Object() {};
        for (Class<?> type : new Class<?>[] {Ordinary.class, Contract.class, Choice.class,
                Pair.class, Meta.class, Member.class, Local.class, anonymous.getClass(),
                Ordinary[].class, int.class, void.class}) {
            ask(type);
        }
        System.out.println(Ordinary.class.getAnnotation(Invisible.class));
        System.out.println(Ordinary.class.getAnnotation(Removed.class));
        Class<?> c = Ordinary.class;
        nullArgument(() -> c.getAnnotation(null));
        nullArgument(() -> c.isAnnotationPresent(null));
        nullArgument(() -> c.getDeclaredAnnotation(null));
        nullArgument(() -> c.getAnnotationsByType(null));
        nullArgument(() -> c.getDeclaredAnnotationsByType(null));
    }
}
