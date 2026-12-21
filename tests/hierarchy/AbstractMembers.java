import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Compares the library class folder named by the argument with this JDK. For each type of both,
 * prints what the library leaves abstract and the JDK does not:
 * "class NAME" for the class itself, and "method NAME METHOD DESCRIPTOR" for a method. The last
 * line is "compared N".
 */
public class AbstractMembers {
    private static final int ABSTRACT = 0x0400;
    private static final int INTERFACE = 0x0200;
    private static final int STATIC = 0x0008;
    private static final int PRIVATE = 0x0002;
    private static final int PUBLIC_OR_PROTECTED = 0x0001 | 0x0004;

    public static void main(String[] args) throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(Path.of(args[0]))) {
            files = walk.filter(p -> p.toString().endsWith(".class")).toList();
        }
        TreeSet<String> found = new TreeSet<>();
        int compared = 0;
        for (Path file : files) {
            ClassModel ours = ClassFile.of().parse(file);
            String name = ours.thisClass().asInternalName();
            ClassModel theirs = jdk(name);
            if (theirs == null) {
                continue;
            }
            compared++;
            if ((flags(ours) & (ABSTRACT | INTERFACE)) == ABSTRACT && (flags(theirs) & ABSTRACT) == 0) {
                found.add("class " + name);
            }
            for (MethodModel method : ours.methods()) {
                int flags = method.flags().flagsMask();
                if ((flags & ABSTRACT) == 0 || (flags & PUBLIC_OR_PROTECTED) == 0) {
                    continue;
                }
                String id = method.methodName().stringValue();
                String descriptor = method.methodType().stringValue();
                if (implemented(theirs, id, descriptor)) {
                    found.add("method " + name + " " + id + " " + descriptor);
                }
            }
        }
        found.forEach(System.out::println);
        System.out.println("compared " + compared);
    }

    private static ClassModel jdk(String name) throws IOException {
        try (InputStream in = ClassLoader.getPlatformClassLoader().getResourceAsStream(name + ".class")) {
            return in == null ? null : ClassFile.of().parse(in.readAllBytes());
        }
    }

    private static int flags(ClassModel type) {
        return type.flags().flagsMask();
    }

    /** Whether a JDK type has a body for the instance method, declared or inherited. */
    private static boolean implemented(ClassModel type, String name, String descriptor) throws IOException {
        for (MethodModel method : type.methods()) {
            if (method.methodName().equalsString(name) && method.methodType().equalsString(descriptor)
                    && (method.flags().flagsMask() & (STATIC | PRIVATE)) == 0) {
                return (method.flags().flagsMask() & ABSTRACT) == 0;
            }
        }
        List<String> parents = new ArrayList<>();
        if ((flags(type) & INTERFACE) == 0) {
            type.superclass().ifPresent(s -> parents.add(s.asInternalName()));
        }
        type.interfaces().forEach(i -> parents.add(i.asInternalName()));
        for (String parent : parents) {
            // `Object`'s methods are not inherited by an interface, so one it redeclares stays abstract.
            if (implemented(jdk(parent), name, descriptor)) {
                return true;
            }
        }
        return false;
    }
}
