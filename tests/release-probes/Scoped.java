public class Scoped {
    static final ScopedValue<String> NAME = ScopedValue.newInstance();
    public static void main(String[] args) { ScopedValue.where(NAME, "x").run(() -> System.out.println(NAME.get())); }
}
