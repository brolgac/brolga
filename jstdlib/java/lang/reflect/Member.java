package java.lang.reflect;

/** A member of a class. Members cannot be found at run time, so this declares little. */
public interface Member {
    Class<?> getDeclaringClass();

    String getName();
}
