// Compiled against a java.base patched with a concrete ZoneRules (patched-jdk/), so this `new`
// names a class library type that is abstract here.
public class NewAbstractLibraryClass {
    public static void main(String[] args) {
        System.out.println(new java.time.zone.ZoneRules() != null);
    }
}
