import java.lang.annotation.*;

public class AnnotationReach {
    @Retention(RetentionPolicy.RUNTIME) @interface KeptMarker {}
    enum UnusedColor { RED }
    @Retention(RetentionPolicy.RUNTIME) @interface UnusedMarker { UnusedColor value(); }
    @KeptMarker @UnusedMarker(UnusedColor.RED) static class UsedOwner {}
    @KeptMarker static class UnusedOwner {}

    public static void main(String[] args) {
        System.out.println(UsedOwner.class.getAnnotation(KeptMarker.class).annotationType().getName());
    }
}
