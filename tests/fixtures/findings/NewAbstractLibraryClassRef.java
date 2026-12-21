import java.time.zone.ZoneRules;
import java.util.function.Supplier;

// Compiled against a java.base patched with a concrete ZoneRules (patched-jdk/), so this
// constructor reference names a class library type that is abstract here.
public class NewAbstractLibraryClassRef {
    public static void main(String[] args) {
        Supplier<ZoneRules> make = ZoneRules::new;
        System.out.println(make.get() != null);
    }
}
