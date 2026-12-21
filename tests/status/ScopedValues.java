// Binding a scoped value for the length of a call.
public class ScopedValues {
    static final ScopedValue<String> USER = ScopedValue.newInstance();

    public static void main(String[] args) {
        ScopedValue.where(USER, "ada").run(() -> System.out.println(USER.get()));
    }
}
