package java.lang;

/** The class and constant name supplied to the constructor, per the two accessors. */
@SuppressWarnings("rawtypes")
public class EnumConstantNotPresentException extends RuntimeException {
    private final Class<? extends Enum> type;
    private final String name;

    public EnumConstantNotPresentException(Class<? extends Enum> enumType, String constantName) {
        super(enumType.getName() + "." + constantName);
        type = enumType;
        name = constantName;
    }

    public Class<? extends Enum> enumType() {
        return type;
    }

    public String constantName() {
        return name;
    }
}
