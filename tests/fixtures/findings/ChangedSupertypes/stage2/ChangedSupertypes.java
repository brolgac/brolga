// The JVM refuses to load the classes whose supertype changed kind, which the compiler does not
// model, so each use of one is a finding.
public class ChangedSupertypes {
    public static void main(String[] args) {
        System.out.println(Calls.subclass());
        System.out.println(Calls.implementer());
        System.out.println(Calls.grandchild(null));
        System.out.println(Calls.throughInterface(null));
        System.out.println(Calls.throughAbstract(null));
        System.out.println(Calls.typeTest(null));
        System.out.println(Calls.arrayOf());
        System.out.println(Calls.lambda());
        System.out.println(Calls.reference());
        System.out.println(Calls.switchLabel(null));
        System.out.println(Calls.enumLabel(null));
        System.out.println(Calls.catching());
        System.out.println(Calls.lambdaType());
    }
}
