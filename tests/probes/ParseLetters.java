import java.time.Duration;
import java.time.Period;

// Duration.parse and Period.parse on characters whose upper or lower case is a unit letter: U+017F
// (long s, upper case S), the Kelvin sign and dotless i. OpenJDK 25 rejects them all, so classlib's
// parsers compare ASCII letters only. U+017F is the only character outside ASCII whose upper case
// is one of P, T, D, H, M, S, Y or W.
//
// Run: java tests/probes/ParseLetters.java
public class ParseLetters {
    static String t(java.util.function.Supplier<Object> s) {
        try { return "= " + s.get(); } catch (RuntimeException e) { return e.getClass().getSimpleName() + " at " + (e instanceof java.time.format.DateTimeParseException p ? p.getErrorIndex() : -1); }
    }
    public static void main(String[] args) {
        for (String d : new String[] {"PT1ſ", "PT1.5ſ", "-PT2ſ", "P1DT1ſ", "PT1H1ſ", "PT1K", "PT1ı", "ſT1S"})
            System.out.println("duration " + d.chars().mapToObj(c -> c < 128 ? String.valueOf((char) c) : String.format("\\u%04X", c)).reduce("", String::concat) + " " + t(() -> Duration.parse(d)));
        for (String p : new String[] {"P1ſ", "P1Yſ", "P1K"})
            System.out.println("period " + p.chars().mapToObj(c -> c < 128 ? String.valueOf((char) c) : String.format("\\u%04X", c)).reduce("", String::concat) + " " + t(() -> Period.parse(p)));
    }
}
