import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Reads internal class names, one per line, from the file named by the argument. For each one the
 * JDK has as a public or protected type, prints "name supertype" for every such supertype.
 */
public class JdkSupertypes {
    public static void main(String[] args) throws Exception {
        ClassLoader loader = ClassLoader.getPlatformClassLoader();
        for (String name : Files.readAllLines(Path.of(args[0]))) {
            Class<?> type;
            try {
                type = Class.forName(name.replace('/', '.'), false, loader);
            } catch (ClassNotFoundException e) {
                continue;
            }
            if (!visible(type)) {
                continue;
            }
            Set<Class<?>> supertypes = new LinkedHashSet<>();
            collect(type, supertypes);
            for (Class<?> supertype : supertypes) {
                if (supertype != type && visible(supertype)) {
                    System.out.println(name + " " + supertype.getName().replace('.', '/'));
                }
            }
        }
    }

    private static boolean visible(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getDeclaringClass()) {
            if ((c.getModifiers() & (Modifier.PUBLIC | Modifier.PROTECTED)) == 0) {
                return false;
            }
        }
        return true;
    }

    private static void collect(Class<?> type, Set<Class<?>> out) {
        if (type == null || !out.add(type)) {
            return;
        }
        collect(type.getSuperclass(), out);
        for (Class<?> i : type.getInterfaces()) {
            collect(i, out);
        }
    }
}
