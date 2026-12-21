import java.util.Locale;
import java.util.ResourceBundle;

/** {@code getBundle} with a module, which finds bundles in a named module. */
public class ResourceBundleModule {
    static ResourceBundle load(Module module) {
        return ResourceBundle.getBundle("messages", Locale.ROOT, module);
    }

    public static void main(String[] args) {
        ResourceBundle b = load(ResourceBundleModule.class.getModule());
        System.out.println(b.getString("k"));
    }
}
