public class NativeMethod {
    static native int probe();
    public static void main(String[] args) { System.out.println(probe()); }
}
