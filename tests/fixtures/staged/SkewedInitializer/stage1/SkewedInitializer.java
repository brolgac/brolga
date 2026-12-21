public class SkewedInitializer {
    public static void main(String[] args) {
        System.out.println("before the first use");
        try {
            System.out.println(Holder.ALL.length);
        } catch (ExceptionInInitializerError e) {
            System.out.println("initializer threw " + e.getCause());
        }
    }
}
