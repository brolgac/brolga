package other;

public class Outer {
    // The class file of a protected nested class is public.
    protected static class Nested {
        public static String go() {
            return "old";
        }
    }
}
