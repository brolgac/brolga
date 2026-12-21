// `lookup` calls `apply` on a parameter of interface type. Every caller passes a lambda or a method
// reference, never null, but a call argument is not narrowed and a declared interface type proves
// nothing, so the null check on `source` stays.

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

public final class InterfaceParameterNullCheck {
    private final String key;

    InterfaceParameterNullCheck(String key) {
        this.key = key;
    }

    // `source` is the only receiver here that is neither `this` nor a `String`.
    String lookup(String prefix, Function<String, String> source) {
        if (prefix.isEmpty()) {
            return "-";
        }
        String value = source.apply(key);
        return value == null ? prefix + "absent" : prefix + value.strip();
    }

    public static void main(String[] args) {
        Map<String, String> headers = new HashMap<>();
        headers.put("x-key", "  secret ");
        InterfaceParameterNullCheck present = new InterfaceParameterNullCheck("x-key");
        InterfaceParameterNullCheck absent = new InterfaceParameterNullCheck("y-key");
        System.out.println(present.lookup("h:", headers::get));
        System.out.println(absent.lookup("h:", headers::get));
        System.out.println(present.lookup("", headers::get));
        System.out.println(present.lookup("blank:", k -> "   "));
        System.out.println(present.lookup("none:", k -> null));
        System.out.println(present.lookup("echo:", k -> k + k));
    }
}
