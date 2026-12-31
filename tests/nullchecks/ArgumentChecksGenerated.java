import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.NullUnmarked;

/**
 * Marked code that a tool wrote gets no test of its arguments, and a {@code Nullable} counts from
 * any library.
 */
@NullMarked
public class ArgumentChecksGenerated {
    @Retention(RetentionPolicy.CLASS)
    @Target({ElementType.TYPE, ElementType.METHOD, ElementType.CONSTRUCTOR})
    @interface Generated {}

    @Retention(RetentionPolicy.CLASS)
    @Target(ElementType.PARAMETER)
    @interface Nullable {}

    static String written(String name) {
        /*check:name*/
        return "written ran";
    }

    static String elsewhere(@Nullable String name) {
        return "elsewhere ran";
    }

    @Generated
    static String method(String name) {
        return "method ran";
    }

    static class Half {
        final String made;

        @Generated
        Half(String name) {
            made = "constructor ran";
        }

        String written(String name) {
            /*check:name*/
            return "beside it ran";
        }
    }

    @Generated
    static class Whole {
        static String of(String name) {
            return "class ran";
        }

        static class Inner {
            static String of(String name) {
                return "nested ran";
            }
        }
    }

    @NullUnmarked
    static class Calls {
        static void show(UnaryOperator<String> call) {
            try {
                System.out.println(call.apply(null));
            } catch (NullPointerException e) {
                System.out.println("NullPointerException " + e.getMessage());
            }
        }
    }

    public static void main(String[] args) {
        Calls.show(ArgumentChecksGenerated::written);
        Calls.show(ArgumentChecksGenerated::elsewhere);
        Calls.show(ArgumentChecksGenerated::method);
        Calls.show(name -> new Half(name).made);
        Calls.show(name -> new Half("x").written(name));
        Calls.show(Whole::of);
        Calls.show(Whole.Inner::of);
    }
}
