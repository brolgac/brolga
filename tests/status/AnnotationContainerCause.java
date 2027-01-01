import java.lang.annotation.Annotation;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.AnnotatedElement;

/** A container written by the program throws when its annotations are read. */
public class AnnotationContainerCause {
    @Retention(RetentionPolicy.RUNTIME) @Repeatable(Notes.class) @interface Note {}
    @Retention(RetentionPolicy.RUNTIME) @interface Notes { Note[] value(); }

    record Broken() implements Notes {
        public Class<Notes> annotationType() { return Notes.class; }
        public Note[] value() { throw new IllegalStateException("broken"); }
    }
    record Element() implements AnnotatedElement {
        public Annotation[] getDeclaredAnnotations() { return new Annotation[] {new Broken()}; }
        public Annotation[] getAnnotations() { return getDeclaredAnnotations(); }
        public <A extends Annotation> A getAnnotation(Class<A> type) { return getDeclaredAnnotation(type); }
    }

    public static void main(String[] args) {
        try {
            new Element().getAnnotationsByType(Note.class);
        } catch (Error e) {
            System.out.println(e.getCause().getClass().getName());
        }
    }
}
