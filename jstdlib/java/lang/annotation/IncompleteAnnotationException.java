package java.lang.annotation;

import java.util.Objects;

public class IncompleteAnnotationException extends RuntimeException {
    private final Class<? extends Annotation> type;
    private final String name;

    public IncompleteAnnotationException(Class<? extends Annotation> annotationType, String elementName) {
        super(annotationType.getName() + " missing element " + Objects.requireNonNull(elementName));
        type = annotationType;
        name = elementName;
    }

    public Class<? extends Annotation> annotationType() {
        return type;
    }

    public String elementName() {
        return name;
    }
}
