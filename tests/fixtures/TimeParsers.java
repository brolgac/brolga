import java.time.Duration;
import java.time.Period;
import java.time.format.DateTimeParseException;
import java.util.function.Function;

// Duration.parse and Period.parse on strings from a seeded generator: valid forms first, then the
// same forms mutated (case, signs, separators, digit runs that overflow, truncations, deletions).
// Each line is the input and either the parsed value or the exception, with its error index.
public class TimeParsers {
    static final int COUNT = 2500;
    static long seed = 0x5DEECE66DL;

    static int next(int bound) {
        seed = seed * 6364136223846793005L + 1442695040888963407L;
        return (int) ((seed >>> 33) % bound);
    }

    static boolean chance(int percent) {
        return next(100) < percent;
    }

    static final String[] BIG = {
        "9223372036854775807", "9223372036854775808", "-9223372036854775808", "-9223372036854775809",
        "2147483647", "2147483648", "-2147483648", "-2147483649", "106751991167300", "106751991167301",
        "153722867280912930", "153722867280912931", "2562047788015215", "2562047788015216", "306783378", "306783379",
        "99999999999999999999", "0000000000000000000000001", "9", "99", "999", "0", "00",
    };

    static String number(boolean signed) {
        String n;
        if (chance(15)) {
            n = BIG[next(BIG.length)];
        } else {
            StringBuilder sb = new StringBuilder();
            int digits = 1 + next(chance(80) ? 3 : 12);
            for (int i = 0; i < digits; i++) {
                sb.append((char) ('0' + (chance(30) ? 9 : next(10))));
            }
            n = sb.toString();
        }
        if (signed && !n.startsWith("-") && chance(30)) {
            n = (chance(50) ? "-" : "+") + n;
        }
        return n;
    }

    static String letter(char c) {
        return chance(15) ? String.valueOf(Character.toLowerCase(c)) : String.valueOf(c);
    }

    static String sign() {
        int r = next(10);
        return r < 7 ? "" : r < 9 ? "-" : "+";
    }

    static String duration() {
        StringBuilder sb = new StringBuilder(sign()).append(letter('P'));
        boolean days = chance(40);
        if (days) {
            sb.append(number(true)).append(letter('D'));
        }
        if (!days || chance(70)) {
            sb.append(letter('T'));
            boolean any = false;
            if (chance(50)) {
                sb.append(number(true)).append(letter('H'));
                any = true;
            }
            if (chance(50)) {
                sb.append(number(true)).append(letter('M'));
                any = true;
            }
            if (!any || chance(50)) {
                sb.append(number(true));
                if (chance(40)) {
                    sb.append(chance(70) ? '.' : ',');
                    int digits = 1 + next(chance(85) ? 9 : 12);
                    for (int i = 0; i < digits; i++) {
                        sb.append((char) ('0' + next(10)));
                    }
                }
                sb.append(letter('S'));
            }
        }
        return sb.toString();
    }

    static String period() {
        StringBuilder sb = new StringBuilder(sign()).append(letter('P'));
        boolean any = false;
        for (char unit : new char[] {'Y', 'M', 'W', 'D'}) {
            if (chance(50)) {
                sb.append(number(true)).append(letter(unit));
                any = true;
            }
        }
        if (!any) {
            sb.append(number(true)).append(letter("YMWD".charAt(next(4))));
        }
        return sb.toString();
    }

    static final String NOISE = "PTDHMSYWpthms+-.,0123456789 _xZ";

    static String mutate(String s) {
        StringBuilder sb = new StringBuilder(s);
        int edits = 1 + next(3);
        for (int e = 0; e < edits && sb.length() > 0; e++) {
            int at = next(sb.length());
            switch (next(8)) {
                case 0 -> sb.setCharAt(at, Character.isUpperCase(sb.charAt(at))
                        ? Character.toLowerCase(sb.charAt(at)) : Character.toUpperCase(sb.charAt(at)));
                case 1 -> sb.insert(at, chance(50) ? '-' : '+');
                case 2 -> sb.setCharAt(at, ".,:;".charAt(next(4)));
                case 3 -> {
                    int digits = 5 + next(20);
                    StringBuilder run = new StringBuilder();
                    for (int i = 0; i < digits; i++) {
                        run.append((char) ('0' + next(10)));
                    }
                    sb.insert(at, run);
                }
                case 4 -> sb.setLength(at);
                case 5 -> sb.deleteCharAt(at);
                case 6 -> sb.insert(at, NOISE.charAt(next(NOISE.length())));
                default -> sb.insert(at, sb.substring(at, Math.min(sb.length(), at + 1 + next(4))));
            }
        }
        return sb.toString();
    }

    static String outcome(String text, Function<String, Object> parse) {
        try {
            return "= " + parse.apply(text);
        } catch (DateTimeParseException e) {
            return "rejected at " + e.getErrorIndex() + ": " + e.getMessage();
        } catch (RuntimeException e) {
            // Only the class: HotSpot can drop the message of an intrinsic's exception once the
            // method is compiled. TimeDates pins the message once.
            return "threw " + e.getClass().getName();
        }
    }

    static void run(String name, java.util.function.Supplier<String> gen, Function<String, Object> parse) {
        for (int i = 0; i < COUNT; i++) {
            String text = gen.get();
            if (i >= COUNT / 5) {
                text = mutate(text);
            }
            System.out.println(name + " " + i + " [" + text + "] " + outcome(text, parse));
        }
    }

    // tests/probes/ParseLetters.java: the unit letters are ASCII only, so U+017F (long s), whose
    // upper case is S, is rejected. The input is printed escaped.
    static void letters() {
        for (String text : new String[] {"PT1\u017F", "PT1.5\u017F", "-PT2\u017F", "P1DT1\u017F", "PT1H1\u017F",
                "\u017FT1S", "PT1\u212A", "PT1\u0131", "P1\u017F", "P1Y\u017F", "P1\u212A"}) {
            StringBuilder shown = new StringBuilder();
            for (char c : text.toCharArray()) {
                shown.append(c < 128 ? String.valueOf(c) : "\\u" + Integer.toHexString(0x10000 | c).substring(1).toUpperCase());
            }
            System.out.println("letters [" + shown + "] duration " + outcome(text, Duration::parse)
                    + " | period " + outcome(text, Period::parse));
        }
    }

    public static void main(String[] args) {
        letters();
        run("duration", TimeParsers::duration, Duration::parse);
        run("period", TimeParsers::period, Period::parse);
    }
}
