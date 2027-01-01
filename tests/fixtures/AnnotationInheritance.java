import java.lang.annotation.*;
import java.lang.reflect.AnnotatedElement;
import java.util.Arrays;

public class AnnotationInheritance {
    @Retention(RetentionPolicy.RUNTIME) @Inherited @Repeatable(Tags.class)
    @interface Tag { int value(); }
    @Retention(RetentionPolicy.RUNTIME) @Inherited
    @interface Tags { Tag[] value(); }
    @Retention(RetentionPolicy.RUNTIME) @interface Local {}
    @Tag(1) @Local static class Base {}
    static class Child extends Base {}
    @Tag(2) @Tag(3) static class Many extends Child {}
    static class Grandchild extends Many {}
    @Tag(4) static class One extends Many {}
    @Tags({@Tag(5)}) @Tag(6) static class Mixed extends Base {}
    @Tag(7) @Tags({@Tag(8)}) static class Reverse {}
    @Tags({}) static class Empty extends Base {}
    @Tag(9) interface Contract {}
    static class Implementor implements Contract {}

    // No class carries Note or Notes. Only the element supplies them.
    @Retention(RetentionPolicy.RUNTIME) @Repeatable(Notes.class)
    @interface Note { int value(); }
    @Retention(RetentionPolicy.RUNTIME) @interface Notes { Note[] value(); }
    record Single(int value) implements Note {
        public Class<Note> annotationType() { return Note.class; }
    }
    record Group(Note[] value) implements Notes {
        public Class<Notes> annotationType() { return Notes.class; }
    }
    /** A container that fails when it is read. */
    record Broken(boolean error) implements Notes {
        public Class<Notes> annotationType() { return Notes.class; }
        public Note[] value() {
            if (error) throw new AssertionError("broken");
            throw new IllegalStateException("broken");
        }
    }
    record Element(Annotation[] annotations) implements AnnotatedElement {
        public Annotation[] getDeclaredAnnotations() { return annotations == null ? null : annotations.clone(); }
        public Annotation[] getAnnotations() { return getDeclaredAnnotations(); }
        public <A extends Annotation> A getAnnotation(Class<A> type) { return getDeclaredAnnotation(type); }
    }

    public static void main(String[] args) {
        for (Class<?> c : new Class<?>[] {Base.class, Child.class, Many.class,
                Grandchild.class, One.class, Mixed.class, Reverse.class, Empty.class,
                Implementor.class}) {
            System.out.println(c.getAnnotation(Tag.class) + " " + c.getDeclaredAnnotation(Tag.class));
            System.out.println(Arrays.toString(c.getAnnotations()));
            System.out.println(Arrays.toString(c.getDeclaredAnnotations()));
            Tag[] tags = c.getAnnotationsByType(Tag.class);
            System.out.println(Arrays.toString(tags));
            if (tags.length > 0) tags[0] = null;
            System.out.println(Arrays.toString(c.getDeclaredAnnotationsByType(Tag.class)));
        }
        System.out.println(Child.class.getAnnotation(Tag.class) == Base.class.getAnnotation(Tag.class));
        AnnotatedElement element = new Element(new Annotation[] {
                new Group(new Note[] {new Single(11), new Single(12)}), new Single(13)});
        for (Note n : element.getDeclaredAnnotationsByType(Note.class)) System.out.println(n.value());
        for (Note n : element.getAnnotationsByType(Note.class)) System.out.println(n.value());
        fails(new Annotation[] {new Broken(false)});
        fails(new Annotation[] {new Broken(true)});
        fails(new Annotation[] {new Group(null)});
        fails(new Annotation[] {new Group(new Note[] {new Single(14), null})});
        fails(null);
    }

    static void fails(Annotation[] annotations) {
        AnnotatedElement element = new Element(annotations);
        for (boolean declared : new boolean[] {true, false}) {
            try {
                Note[] found = declared
                        ? element.getDeclaredAnnotationsByType(Note.class)
                        : element.getAnnotationsByType(Note.class);
                System.out.println(found.length);
            } catch (RuntimeException | Error e) {
                System.out.println(e.getClass().getName());
            }
        }
    }
}
