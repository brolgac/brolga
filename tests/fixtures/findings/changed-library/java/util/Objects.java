package java.util;

/** The class library's class, patched to an interface. */
public interface Objects {
    static int hashCode(Object o) {
        return 0;
    }
}
