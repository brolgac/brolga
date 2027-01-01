import java.lang.annotation.*;

public class AnnotationInitialization {
    static int mark(String message) {
        System.out.println(message);
        return 1;
    }

    enum Item { FIRST; static { mark("enum"); } }
    static class Value { static { mark("value class"); } }
    @Retention(RetentionPolicy.RUNTIME)
    @interface Info {
        int INIT = mark("annotation");
        Item item() default Item.FIRST;
        Class<?> type();
    }
    @Info(type=Value.class) static class Subject { static { mark("subject"); } }

    public static void main(String[] args) {
        mark("before");
        Info info = Subject.class.getAnnotation(Info.class);
        mark("after");
        System.out.println(info.type());
        System.out.println(info.item());
        System.out.println(info == Subject.class.getAnnotation(Info.class));
    }
}
