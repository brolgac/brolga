package java.lang;

public class TypeNotPresentException extends RuntimeException {
    private final String typeName;

    /** The message is "Type " + typeName + " not present", as the JVM prints it. */
    public TypeNotPresentException(String typeName, Throwable cause) {
        super("Type " + typeName + " not present", cause);
        this.typeName = typeName;
    }

    public String typeName() {
        return typeName;
    }
}
