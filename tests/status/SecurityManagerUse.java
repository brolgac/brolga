/** Not planned: the security manager is permanently disabled in recent JDKs. */
public class SecurityManagerUse {
    public static void main(String[] args) {
        System.out.println(System.getSecurityManager());
    }
}
