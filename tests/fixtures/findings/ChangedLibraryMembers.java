import java.math.BigInteger;
import java.util.Arrays;
import java.util.Objects;
import java.util.Random;

// Compiled against the class library in `changed-library/`, whose types differ in shape from
// the one this program is checked against.
public class ChangedLibraryMembers {
    static void classCall(Runnable r) {
        r.run();
    }

    static int interfaceCall(Random r) {
        return r.nextInt();
    }

    static int interfaceStatic() {
        return Objects.hashCode(null);
    }

    static int instanceCall(Arrays a) {
        return a.hashCode(new int[0]);
    }

    static Object instanceField(BigInteger n) {
        return n.ONE;
    }

    public static void main(String[] args) {
        classCall(null);
        interfaceCall(null);
        interfaceStatic();
        instanceCall(null);
        instanceField(null);
    }
}
