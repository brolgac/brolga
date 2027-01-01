package java.lang;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** The boot layer and the empty layer it stands on: a program from the class path has no other. */
public final class ModuleLayer {
    // No static initializer here: the compiler orders initializers over every library class, so
    // one would move others in programs that never ask for a layer.
    private static ModuleLayer boot;

    private final Map<String, Module> named = new HashMap<>();
    private final Set<Module> modules;
    private final List<ModuleLayer> parents;

    private ModuleLayer(String[] names, List<ModuleLayer> parents) {
        Module[] made = new Module[names.length];
        for (int i = 0; i < names.length; i++) {
            made[i] = new Module(names[i], this);
            named.put(names[i], made[i]);
        }
        modules = Set.of(made);
        this.parents = parents;
    }

    public static synchronized ModuleLayer boot() {
        if (boot == null) {
            // A probe on the JVM: the boot layer's one parent has no module and no parent.
            ModuleLayer empty = new ModuleLayer(new String[0], List.of());
            boot = new ModuleLayer(bootNames(), List.of(empty));
        }
        return boot;
    }

    public Optional<Module> findModule(String name) {
        // No parent has a module to search.
        return Optional.ofNullable(named.get(Objects.requireNonNull(name)));
    }

    public Set<Module> modules() {
        return modules;
    }

    public List<ModuleLayer> parents() {
        return parents;
    }

    /** As a probe prints it: the names in the order of {@link #modules}, and empty for none. */
    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        for (Module module : modules) {
            if (!text.isEmpty()) {
                text.append(", ");
            }
            text.append(module.getName());
        }
        return text.toString();
    }

    // The names in modules() of the boot layer for a program from the class path, as a probe on
    // OpenJDK 25 for Linux printed them. The fixture ModuleLayers compares them with the JVM's,
    // so a JDK with another list fails it.
    private static String[] bootNames() {
        return new String[] {
            "java.base", "java.compiler", "java.datatransfer", "java.desktop", "java.instrument",
            "java.logging", "java.management", "java.management.rmi", "java.naming", "java.net.http",
            "java.prefs", "java.rmi", "java.scripting", "java.security.jgss", "java.security.sasl",
            "java.smartcardio", "java.sql", "java.sql.rowset", "java.transaction.xa", "java.xml",
            "java.xml.crypto", "jdk.accessibility", "jdk.attach", "jdk.charsets", "jdk.compiler",
            "jdk.crypto.cryptoki", "jdk.dynalink", "jdk.editpad", "jdk.httpserver", "jdk.internal.ed",
            "jdk.internal.jvmstat", "jdk.internal.le", "jdk.internal.md", "jdk.internal.opt",
            "jdk.jartool", "jdk.javadoc", "jdk.jconsole", "jdk.jdeps", "jdk.jdi", "jdk.jdwp.agent",
            "jdk.jfr", "jdk.jlink", "jdk.jpackage", "jdk.jshell", "jdk.jsobject", "jdk.jstatd",
            "jdk.localedata", "jdk.management", "jdk.management.agent", "jdk.management.jfr",
            "jdk.naming.dns", "jdk.naming.rmi", "jdk.net", "jdk.nio.mapmode", "jdk.sctp",
            "jdk.security.auth", "jdk.security.jgss", "jdk.unsupported", "jdk.unsupported.desktop",
            "jdk.xml.dom", "jdk.zipfs",
        };
    }
}
