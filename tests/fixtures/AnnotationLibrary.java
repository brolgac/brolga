import java.lang.annotation.*;
import java.util.Arrays;
import java.util.Optional;

@SuppressWarnings("removal")
public class AnnotationLibrary {
    public static void main(String[] args) {
        System.out.println(Runnable.class.getDeclaredAnnotation(FunctionalInterface.class));
        System.out.println(java.io.FileFilter.class.isAnnotationPresent(FunctionalInterface.class));
        Deprecated obsolete = java.security.AccessController.class.getAnnotation(Deprecated.class);
        System.out.println(obsolete.since() + " " + obsolete.forRemoval());
        System.out.println(Arrays.toString(Deprecated.class.getAnnotation(Target.class).value()));
        System.out.println(FunctionalInterface.class.getAnnotation(Retention.class).value());
        for (Class<?> type : new Class<?>[] {Integer.class, Optional.class, java.time.LocalDate.class}) {
            for (Annotation marker : type.getAnnotations()) {
                if (marker.annotationType().getName().equals("jdk.internal.ValueBased")) continue;
                System.out.println(marker.annotationType().getName());
                System.out.println(Arrays.toString(marker.annotationType().getDeclaredAnnotations()));
            }
        }
    }
}
