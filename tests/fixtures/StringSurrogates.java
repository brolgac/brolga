// String constants are arbitrary UTF-16, including unpaired surrogates, which the class file
// stores as modified UTF-8. Code units are printed as numbers, because printing a lone
// surrogate replaces it on output.
public class StringSurrogates {
    static final String HIGH = "\uD801";
    static final String LOW = "\uDC37";

    static String units(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append((int) s.charAt(i));
        }
        return s.length() + ":[" + sb + "]";
    }

    static String label(String s) {
        switch (s) {
            case "\uD801":
                return "high";
            case "\uDC37":
                return "low";
            case "𐐷":
                return "pair";
            default:
                return "other";
        }
    }

    public static void main(String[] args) {
        System.out.println(units(HIGH) + " " + units(LOW));
        System.out.println(units("a\uD800b\uDFFFc"));
        System.out.println(units("\uDBFF\uDBFF"));
        System.out.println(units("\uDC00\uD800"));
        System.out.println(units("𐐷") + " " + units("𐐷".substring(1)));
        System.out.println(units("\u0000\uD800\u0000"));

        // Concatenation recipes carry constants too.
        int n = args.length;
        String mixed = "<" + n + "\uDC00" + n + "\uD83D>";
        System.out.println(units(mixed));
        System.out.println(units(HIGH + LOW) + " " + (HIGH + LOW).equals("𐐷"));

        // Equal literals are one interned object.
        System.out.println(("\uD800" == "\uD800") + " " + (HIGH == "\uD801") + " " + ("\uD800" == "�"));
        System.out.println(HIGH.equals("�") + " " + HIGH.equals("\uD801".concat("")));

        String[] keys = {HIGH, LOW, HIGH + LOW, "�", "?"};
        for (String key : keys) {
            System.out.println(label(key.concat("")));
        }
        System.out.println(HIGH.hashCode() + " " + "𐏿".hashCode() + " " + "\uDFFF\uD800".hashCode());
    }
}
