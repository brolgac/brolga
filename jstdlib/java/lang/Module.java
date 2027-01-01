package java.lang;

import java.lang.reflect.AnnotatedElement;

/** A named module of the boot layer. Nothing here hands out an unnamed one. */
public final class Module implements AnnotatedElement {
    private final String name;
    private final ModuleLayer layer;

    Module(String name, ModuleLayer layer) {
        this.name = name;
        this.layer = layer;
    }

    public String getName() {
        return name;
    }

    public boolean isNamed() {
        return true;
    }

    public ModuleLayer getLayer() {
        return layer;
    }

    @Override
    public String toString() {
        return "module " + name;
    }
}
