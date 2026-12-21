package java.security;

/** An entity such as a user or group. {@code implies} is not provided, because it needs {@code Subject}. */
public interface Principal {
    boolean equals(Object another);

    String toString();

    int hashCode();

    String getName();
}
