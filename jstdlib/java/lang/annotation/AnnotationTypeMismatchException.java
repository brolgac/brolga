package java.lang.annotation;

import java.lang.reflect.Method;

public class AnnotationTypeMismatchException extends RuntimeException {
    private final Method member;
    private final String actual;

    public AnnotationTypeMismatchException(Method element, String foundType) {
        super("Incorrectly typed data found for annotation element " + element
                + " (Found data of type " + foundType + ")");
        member = element;
        actual = foundType;
    }

    public Method element() {
        return member;
    }

    public String foundType() {
        return actual;
    }
}
