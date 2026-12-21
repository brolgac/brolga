// The class library lacks javax.security.auth.Destroyable, an interface of the JDK, so a class
// that implements it still loads. Object's getClass through that type is the one call that does
// not need the interface's methods.
public class MissingJdkInterfaceReceiver {
    static final class Key implements javax.security.auth.Destroyable {}

    static void twice(javax.security.auth.Destroyable d) {
        System.out.println(d.getClass().getName());
        System.out.println(d.getClass().getSimpleName());
    }

    public static void main(String[] args) {
        javax.security.auth.Destroyable exact = new Key();
        System.out.println(exact.getClass().getName());
        twice(new Key());
        try {
            twice(null);
        } catch (NullPointerException e) {
            System.out.println("null receiver");
        }
    }
}
