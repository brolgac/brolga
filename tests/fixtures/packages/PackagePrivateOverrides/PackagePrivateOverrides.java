import pp.a.A;
import pp.a.C;
import pp.a.Q;
import pp.a.SuperParent;
import pp.b.B;
import pp.b.D;
import pp.b.Named;
import pp.b.P;
import pp.b.R;
import pp.b.SubParentPackage;
import pp.b.SubParentPublic;

/**
 * A package-private method is overridden only by a method of its own package (JVMS 5.4.5).
 * Calls made from package {@code a} dispatch to {@code a}'s method family, calls from {@code b}
 * to {@code b}'s, and a public method in between joins the families below it.
 */
public class PackagePrivateOverrides {
    public static void main(String[] args) {
        A[] objects = {new A(), new B(), new C(), new D(), new P(), new Q(), new R()};
        for (A object : objects) {
            String name = object.getClass().getSimpleName();
            StringBuilder line = new StringBuilder(name).append(": from a ").append(object.callFromA());
            if (object instanceof B b) {
                line.append(", from b ").append(b.callFromB());
            }
            if (object instanceof P p) {
                line.append(", public ").append(p.m());
            }
            if (object instanceof Named n) {
                line.append(", interface ").append(n.m());
            }
            System.out.println(line);
        }

        SuperParent[] parents = {new SuperParent(), new SubParentPackage(), new SubParentPublic()};
        for (SuperParent parent : parents) {
            System.out.println(parent.getClass().getSimpleName() + ": " + parent.describe());
        }
        System.out.println(new SubParentPackage().ownFun() + " " + new SubParentPackage().ownBar(4));
        System.out.println(new SubParentPublic().fun() + " " + new SubParentPublic().bar(4));
    }
}
