import java.util.Arrays;

// Each class named Launch... is launched by itself.

class LaunchShapes {
    void main() {
        System.out.println("the file's own class");
    }
}

class LaunchInstance {
    static String trace = "clinit";

    static {
        System.out.println("static initializer");
    }

    int field = 41;

    {
        System.out.println("instance initializer");
    }

    LaunchInstance() {
        System.out.println("constructor");
    }

    void main(String[] args) {
        System.out.println(trace + " " + ++field + " " + Arrays.toString(args));
    }
}

class LaunchInstanceNoArguments {
    protected void main() {
        System.out.println("instance main()");
    }
}

class LaunchStaticNoArguments {
    static void main() {
        System.out.println("static main()");
    }
}

class LaunchArgumentsWin {
    void main(String... args) {
        System.out.println("main(String...) " + args.length);
    }

    static void main() {
        System.out.println("not this one");
    }
}

class LaunchSkipsUnusable {
    private static void main(String[] args) {
        System.out.println("private");
    }

    void main() {
        System.out.println("the private main(String[]) is passed over");
    }
}

class Parent {
    static {
        System.out.println("Parent initializes");
    }

    void main() {
        System.out.println("Parent.main on " + getClass().getName());
    }
}

class LaunchInherited extends Parent {
    static {
        System.out.println("LaunchInherited initializes");
    }
}

class LaunchOverride extends Parent {
    @Override
    void main() {
        System.out.println("override");
        super.main();
    }
}

class StaticParent {
    static void main(String[] args) {
        System.out.println("StaticParent.main");
    }
}

class LaunchInheritedStatic extends StaticParent {
    static {
        System.out.println("LaunchInheritedStatic initializes");
    }
}

interface Outer {
    default void main(String[] args) {
        System.out.println("Outer.main");
    }
}

interface Inner extends Outer {
    @Override
    default void main(String[] args) {
        System.out.println("Inner.main on " + getClass().getName());
    }
}

class LaunchDefault implements Outer, Inner {
    public void main() {
        System.out.println("an inherited main(String[]) wins over this");
    }
}

class DefaultNoArguments {
    public void main() {
        System.out.println("the superclass wins over the interface");
    }
}

interface AlsoMain {
    default void main() {
        System.out.println("AlsoMain.main");
    }
}

class LaunchSuperclassFirst extends DefaultNoArguments implements AlsoMain {
}

interface LaunchInterface {
    static void main() {
        System.out.println("static main() of an interface");
    }
}

abstract class LaunchAbstractStatic {
    static void main() {
        System.out.println("static main() of an abstract class");
    }
}

record LaunchRecord() {
    void main() {
        System.out.println(this);
    }
}

enum LaunchEnum {
    ONE;

    static void main() {
        System.out.println(Arrays.toString(values()));
    }
}

class LaunchConstructorThrows {
    LaunchConstructorThrows() {
        throw new IllegalStateException("from the constructor");
    }

    void main() {
        System.out.println("not reached");
    }
}

class LaunchMainThrows {
    void main() {
        new Throwable().printStackTrace(System.out);
        deeper();
    }

    void deeper() {
        throw new IllegalStateException("from main");
    }
}
