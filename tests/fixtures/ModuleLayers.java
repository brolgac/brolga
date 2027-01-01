import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The boot layer and its modules as a program from the class path sees them. The order of
 * modules() differs from run to run on a JVM, so it is sorted before it is printed.
 */
public class ModuleLayers {
    interface Action {
        Object run() throws Exception;
    }

    static void show(String what, Action action) {
        try {
            System.out.println(what + " = " + action.run());
        } catch (NullPointerException e) {
            System.out.println(what + " ! NullPointerException");
        } catch (Exception e) {
            System.out.println(what + " ! " + e.getClass().getName());
        }
    }

    static List<String> names(Set<Module> modules) {
        List<String> names = new ArrayList<>();
        for (Module module : modules) {
            names.add(module.getName());
        }
        Collections.sort(names);
        return names;
    }

    static void refuses(String what, Set<Module> set, Module member) {
        show(what + " add", () -> set.add(member));
        show(what + " add null", () -> set.add(null));
        show(what + " remove", () -> set.remove(member));
        show(what + " remove absent", () -> set.remove("x"));
        show(what + " remove null", () -> set.remove(null));
        show(what + " addAll empty", () -> set.addAll(List.of()));
        show(what + " removeAll empty", () -> set.removeAll(List.of()));
        show(what + " retainAll", () -> set.retainAll(new ArrayList<>(set)));
        show(what + " removeIf", () -> set.removeIf(x -> false));
        show(what + " clear", () -> {
            set.clear();
            return "cleared";
        });
        show(what + " size after", set::size);
    }

    public static void main(String[] args) {
        ModuleLayer boot = ModuleLayer.boot();
        Supplier<ModuleLayer> again = ModuleLayer::boot;
        System.out.println("boot same: " + (boot == ModuleLayer.boot()) + " " + (boot == again.get()));

        Set<Module> modules = boot.modules();
        System.out.println("modules same: " + (modules == boot.modules()));
        System.out.println(modules.size() + " " + names(modules));

        Module base = boot.findModule("java.base").get();
        System.out.println(base.getName() + " " + base.isNamed() + " " + base + " "
                + (base.getLayer() == boot) + " " + String.valueOf((Object) base));

        // Every name a module has finds that module, also as a string made while running.
        boolean all = true;
        for (Module module : modules) {
            Module found = boot.findModule(new String(module.getName().toCharArray())).orElse(null);
            all &= found == module && module.getLayer() == boot && module.isNamed()
                    && module.toString().equals("module " + module.getName())
                    && module.equals(found) && module.hashCode() == System.identityHashCode(module)
                    && module.getName() == module.getName();
        }
        System.out.println("each found: " + all);

        String joined = String.join("|", "com", "fasterxml", "jackson", "databind").replace('|', '.');
        for (String name : new String[] {"java.base", "java.sql", "jdk.httpserver", "jdk.zipfs", joined,
                "", "no such", "java.se", "jdk.internal.vm.ci", "Java.base", " java.base",
                "java.base ", "java", "java.base.lang", "module java.base", "ModuleLayers",
                "ALL-UNNAMED", "\u0000"}) {
            Optional<Module> found = boot.findModule(name);
            System.out.println("[" + name.replace("\u0000", "\\0") + "] " + found);
        }
        show("find null", () -> boot.findModule(null));
        System.out.println("optionals equal: "
                + boot.findModule("java.xml").equals(boot.findModule("java.xml")));
        Function<String, Optional<Module>> find = boot::findModule;
        System.out.println(find.apply("java.logging").map(Module::getName).orElse("none")
                + " " + find.andThen(Optional::isPresent).apply("nothing"));

        show("contains", () -> modules.contains(base));
        show("contains other", () -> modules.contains("java.base"));
        show("contains null", () -> modules.contains(null));
        show("containsAll", () -> modules.containsAll(List.of(base)));
        show("containsAll other", () -> modules.containsAll(List.of("x")));
        show("containsAll null element", () -> modules.containsAll(Arrays.asList((Object) null)));
        show("containsAll null", () -> modules.containsAll(null));
        show("empty", modules::isEmpty);
        show("toArray", () -> modules.toArray().getClass().getSimpleName() + " "
                + modules.toArray().length + " " + modules.toArray(new Module[0]).length);
        show("equals copy", () -> modules.equals(new HashSet<>(modules))
                && new HashSet<>(modules).equals(modules)
                && modules.hashCode() == new HashSet<>(modules).hashCode());
        show("stream", () -> modules.stream().map(Module::getName)
                .filter(n -> n.startsWith("java.s")).sorted().toList());
        refuses("modules", modules, base);
        show("modules iterator remove", () -> {
            Iterator<Module> each = modules.iterator();
            each.next();
            each.remove();
            return "removed";
        });

        // toString names the modules in the order modules() gives them.
        String text = boot.toString();
        List<String> ordered = new ArrayList<>();
        for (Module module : modules) {
            ordered.add(module.getName());
        }
        System.out.println("toString in order: " + text.equals(String.join(", ", ordered))
                + " " + text.length());

        List<ModuleLayer> parents = boot.parents();
        System.out.println("parents " + parents.size() + " same " + (parents == boot.parents())
                + " " + parents);
        ModuleLayer empty = parents.get(0);
        System.out.println("[" + empty + "] " + empty.modules() + " " + empty.parents() + " "
                + (empty != boot) + " " + (empty == boot.parents().get(0)));
        show("empty finds", () -> empty.findModule("java.base"));
        show("empty finds nothing", () -> empty.findModule(""));
        show("empty finds null", () -> empty.findModule(null));
        show("empty contains null", () -> empty.modules().contains(null));
        show("empty contains", () -> empty.modules().contains(base));
        refuses("empty modules", empty.modules(), base);
        for (ModuleLayer layer : new ModuleLayer[] {boot, empty}) {
            List<ModuleLayer> above = layer.parents();
            show("parents add", () -> above.add(empty));
            show("parents set", () -> above.set(0, empty));
            show("parents remove", () -> above.remove(empty));
            show("parents remove absent", () -> above.remove("x"));
            show("parents clear", () -> {
                above.clear();
                return "cleared";
            });
            show("parents contains null", () -> above.contains(null));
            show("parents indexOf null", () -> above.indexOf(null));
        }

        Map<Module, String> keyed = new HashMap<>();
        keyed.put(base, "base");
        keyed.put(boot.findModule("java.base").get(), "again");
        System.out.println(keyed.size() + " " + keyed.get(base) + " "
                + base.equals(null) + " " + base.equals("java.base")
                + " " + base.equals(boot.findModule("java.xml").get()));

        AnnotatedElement element = base;
        Object object = element;
        System.out.println((object instanceof AnnotatedElement) + " " + (object instanceof Module)
                + " " + element);
        System.out.println(base.getClass().getName() + " " + boot.getClass().getName() + " "
                + Module.class.getSimpleName() + " " + (base.getClass() == Module.class) + " "
                + Modifier.toString(Module.class.getModifiers()) + " "
                + Modifier.toString(ModuleLayer.class.getModifiers()) + " "
                + Arrays.toString(Module.class.getInterfaces()));
    }
}
