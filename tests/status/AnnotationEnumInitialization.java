import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Only the unrelated annotation has an enum value. */
public class AnnotationEnumInitialization {
    enum Color {
        RED;
        static { System.out.println("enum initialized"); }
    }
    @Retention(RetentionPolicy.RUNTIME) @interface Paint { Color value(); }
    @Retention(RetentionPolicy.RUNTIME) @interface Mark {}
    @Paint(Color.RED) @Mark static class Subject {}

    public static void main(String[] args) {
        System.out.println(Subject.class.getAnnotation(Mark.class) != null);
    }
}
