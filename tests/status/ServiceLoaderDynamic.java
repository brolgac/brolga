import java.util.ServiceLoader;

/** A service chosen at run time: providers are resolved at compile time, so this is refused. */
public class ServiceLoaderDynamic {
    public static void main(String[] args) {
        Class<?> service = args.length > 0 ? Runnable.class : Comparable.class;
        System.out.println(ServiceLoader.load(service).findFirst());
    }
}
