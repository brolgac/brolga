/** Not planned: a compiled program contains no bytecode interpreter to load classes into. */
public class ClassLoading extends ClassLoader {
    Class<?> define(byte[] bytes) {
        return super.defineClass("Missing", bytes, 0, bytes.length);
    }

    public static void main(String[] args) {
        byte[] bytes = new byte[0];
        System.out.println(new ClassLoading().define(bytes));
    }
}
