import java.lang.annotation.*;
import java.util.Arrays;

public class AnnotationElements {
    enum Color { RED, BLUE }
    @interface Nested { String value(); }

    @Retention(RetentionPolicy.RUNTIME)
    @interface Data {
        boolean flag() default true;
        byte b() default -128;
        char c() default 'λ';
        short s() default -255;
        int i() default 1234567;
        long l() default 123456789012345L;
        float f() default -0.0f;
        double d() default Double.NaN;
        String text() default "default";
        Class<?> type() default int.class;
        Color color() default Color.BLUE;
        Nested inner() default @Nested("nested");
        boolean[] flags() default {true, false};
        byte[] bytes() default {-1};
        char[] chars() default {'a', 'b'};
        short[] shorts() default {-2, 3};
        int[] ints() default {13};
        long[] longs() default {Long.MIN_VALUE};
        float[] floats() default {Float.NaN};
        double[] doubles() default {0.25};
        String[] names() default {"x"};
        Class<?>[] types() default {String.class, long[][].class, void.class};
        Color[] colors() default {Color.RED};
        Nested[] items() default {@Nested("first"), @Nested("second")};
        boolean[] noFlags() default {};
        byte[] noBytes() default {};
        char[] noChars() default {};
        short[] noShorts() default {};
        int[] empty() default {};
        long[] noLongs() default {};
        float[] noFloats() default {};
        double[] noDoubles() default {};
        String[] noNames() default {};
        Class<?>[] noTypes() default {};
        Color[] noColors() default {};
        Nested[] noItems() default {};
    }

    @Data(text="changed") static class A {}
    @Data(text="changed", i=1234567) static class B {}
    @Data static class C {}

    @Retention(RetentionPolicy.RUNTIME)
    @interface Label { String value(); }
    @Label("a\"b") static class Named {}
    record Manual(String value) implements Label {
        public Class<? extends Annotation> annotationType() { return Label.class; }
    }

    public static void main(String[] args) {
        Data a = A.class.getAnnotation(Data.class);
        Data b = B.class.getAnnotation(Data.class);
        System.out.println(a.annotationType() == Data.class);
        System.out.println(a.equals(b) + " " + (a.hashCode() == b.hashCode()));
        System.out.println(a.equals(C.class.getAnnotation(Data.class)));
        System.out.println(a.flag() + " " + a.b() + " " + a.c() + " " + a.s() + " " + a.i());
        System.out.println(a.l() + " " + a.f() + " " + a.d() + " " + a.text());
        System.out.println(a.type() + " " + a.color() + " " + a.inner().value());
        System.out.println(Arrays.toString(a.flags()) + Arrays.toString(a.bytes()));
        System.out.println(Arrays.toString(a.chars()) + Arrays.toString(a.shorts()));
        System.out.println(Arrays.toString(a.longs()) + Arrays.toString(a.floats()));
        System.out.println(Arrays.toString(a.doubles()) + Arrays.toString(a.types()));
        System.out.println(Arrays.toString(a.colors()) + Arrays.toString(a.items()));
        a.ints()[0] = 0;
        a.names()[0] = null;
        a.items()[1] = null;
        System.out.println(a.ints()[0] + " " + a.names()[0] + " " + a.items()[1].value());
        System.out.println(a.empty().length + " " + (a.empty() == a.empty()));
        System.out.println(a.ints() == a.ints());
        for (Object array : new Object[] {a.noFlags(), a.noBytes(), a.noChars(), a.noShorts(),
                a.empty(), a.noLongs(), a.noFloats(), a.noDoubles(), a.noNames(), a.noTypes(),
                a.noColors(), a.noItems()}) {
            System.out.println(array.getClass() + " " + java.lang.reflect.Array.getLength(array));
        }
        Label label = Named.class.getAnnotation(Label.class);
        System.out.println(label);
        System.out.println(label.hashCode());
        System.out.println(label.equals(new Manual(label.value())));
        System.out.println(label.equals(new Manual("different")));
        System.out.println(label.equals(null));
    }
}
