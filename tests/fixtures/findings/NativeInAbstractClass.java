// A native method of an abstract class that nothing here extends.
public class NativeInAbstractClass {
    abstract static class Handle {
        native int fd();
    }

    static int use(Handle handle) {
        return handle.fd();
    }

    public static void main(String[] args) {
        System.out.println(use(null));
    }
}
