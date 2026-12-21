import com.sun.demo.C;
import javax.demo.J;
import jdk.demo.K;
import sun.demo.S;

/**
 * Program classes in packages the JDK also uses (javax, sun, jdk, com.sun) and a default-package
 * class named jdk. The JVM prints their frames without a module, as program frames.
 */
public class StackTracePackages {
    static void show(String label, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            System.out.println("== " + label);
            e.printStackTrace(System.out);
            StackTraceElement top = e.getStackTrace()[0];
            System.out.println(top + " module=" + top.getModuleName() + " loader="
                    + top.getClassLoaderName());
        }
    }

    public static void main(String[] args) {
        show("javax", J::fail);
        show("sun", S::fail);
        show("jdk", K::fail);
        show("com.sun", C::fail);
        show("class named jdk", jdk::f);
        show("through a javax frame", () -> J.call(() -> jdk.f()));
    }
}

/** A default-package class whose name is a JDK package name. */
class jdk {
    static void f() {
        throw new UnsupportedOperationException("from jdk");
    }
}
