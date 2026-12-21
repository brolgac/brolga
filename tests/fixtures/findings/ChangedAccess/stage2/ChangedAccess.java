// Each member changed kind and also went out of the caller's reach, so the JVM throws
// `IllegalAccessError`, which the compiler does not model. For the last call the test clears
// `Nest$Open`'s own public flag, which the class's `InnerClasses` entry keeps.
public class ChangedAccess {
    public static void main(String[] args) {
        System.out.println(Calls.instanceNowStaticPrivate());
        System.out.println(Calls.staticNowInstancePrivate());
        System.out.println(Calls.fieldNowStaticPrivate());
        System.out.println(Calls.staticFieldNowPrivate());
        System.out.println(Calls.classNowHiddenInterface());
        System.out.println(Calls.methodNowPackageElsewhere());
        System.out.println(Calls.fieldNowPackageElsewhere());
        System.out.println(Calls.classNowHidden());
        System.out.println(Calls.nestedFlagCleared());
    }
}
