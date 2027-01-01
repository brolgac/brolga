import java.lang.reflect.AnnotatedElement;
import java.util.List;
import java.util.ResourceBundle;
import java.util.ServiceLoader;

/** One call of each kind that the module classes leave out. */
public class ModuleLeftOut {
    public static void main(String[] args) throws Exception {
        ModuleLayer boot = ModuleLayer.boot();
        Module base = boot.findModule("java.base").get();
        System.out.println(ModuleLayer.empty());
        System.out.println(boot.configuration());
        System.out.println(boot.findLoader("java.base"));
        System.out.println(base.getDescriptor());
        System.out.println(base.canRead(base));
        System.out.println(base.getPackages());
        System.out.println(base.getClassLoader());
        System.out.println(base.getResourceAsStream("x"));
        System.out.println(base.getAnnotation(null));
        AnnotatedElement element = base;
        System.out.println(element.getDeclaredAnnotations().length);
        System.out.println(ModuleLeftOut.class.getModule());
        System.out.println(ClassLoader.getSystemClassLoader().getUnnamedModule());
        System.out.println(Class.forName(base, "java.lang.String"));
        System.out.println(ServiceLoader.load(boot, List.class));
        System.out.println(ResourceBundle.getBundle("x", base));
    }
}
