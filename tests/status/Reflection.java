// Looking up and invoking a method by name.
public class Reflection {
    public static void main(String[] args) throws Exception {
        Object length = String.class.getMethod("length").invoke("abc");
        System.out.println(length);
    }
}
