import java.rmi.registry.LocateRegistry;

/** Not planned: remote method invocation needs a JVM. */
public class Rmi {
    public static void main(String[] args) throws Exception {
        System.out.println(LocateRegistry.getRegistry("localhost"));
    }
}
