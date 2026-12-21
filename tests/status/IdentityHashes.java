/** The hash codes of objects whose class does not override hashCode. */
public class IdentityHashes {
    public static void main(String[] args) {
        System.out.println(new Object().hashCode());
        System.out.println(System.identityHashCode(new int[1]));
    }
}
