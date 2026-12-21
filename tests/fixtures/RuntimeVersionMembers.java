/**
 * Runtime.Version parsing, accessors, immutability, equality and comparison against OpenJDK 25.
 */
public class RuntimeVersionMembers {
    static void checkParse(String s) {
        try {
            Runtime.Version v = Runtime.Version.parse(s);
            System.out.println("OK  [" + s + "] str=[" + v + "] ver=" + v.version()
                    + " f=" + v.feature() + " i=" + v.interim() + " u=" + v.update() + " p=" + v.patch()
                    + " pre=" + v.pre() + " bld=" + v.build() + " opt=" + v.optional());
        } catch (RuntimeException e) {
            System.out.println("ERR [" + s + "] " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static void checkCompare(String a, String b) {
        Runtime.Version va = Runtime.Version.parse(a);
        Runtime.Version vb = Runtime.Version.parse(b);
        System.out.println("CMP [" + a + "] [" + b + "] cmp=" + va.compareTo(vb)
                + " cmpIgn=" + va.compareToIgnoreOptional(vb)
                + " eq=" + va.equals(vb)
                + " eqIgn=" + va.equalsIgnoreOptional(vb));
        if (va.equals(vb) && va.hashCode() != vb.hashCode()) {
            System.out.println("HASH MISMATCH: " + a + " vs " + b);
        }
    }

    @SuppressWarnings("deprecation")
    static void checkDeprecated(Runtime.Version v) {
        System.out.println("DEP " + v.major() + "." + v.minor() + "." + v.security());
    }

    public static void main(String[] args) {
        Runtime.Version rv = Runtime.version();
        System.out.println("RUNTIME " + rv.toString() + " " + rv.version()
                + " " + rv.pre() + " " + rv.build() + " " + rv.optional());
        checkDeprecated(rv);

        try {
            rv.version().add(1);
            System.out.println("MUTABLE");
        } catch (UnsupportedOperationException e) {
            System.out.println("IMMUTABLE");
        }

        String[] inputs = {
            null, "", " ", "0", "0.1", "09", "1", "9", "9.0", "9.0.0", "9.0.1", "9.0.0.1",
            "9.01", "9.", "9..1", "9.1.0", "9.1.0.0", "9.1.2.3.4.5", "9.0.1.0.2", "9.0.1.0",
            "9.0-ea", "9.0+1", "9-ea", "9-0", "9-00", "9-01", "9-123", "9-ea1", "9-1ea", "9-",
            "9-ea-beta", "9-ea-foo.bar", "9-ea--a", "9-ea-.", "9-ea.1", "9-ea_1", "9-a.", "9-a..",
            "9+0", "9+00", "9+01", "9+1", "9+", "9+-", "9+-foo", "9+-0", "9+-a.b-c", "9+-.",
            "9+-.a", "9+-a--b", "9+1-", "9+1-foo", "9+1-a-b", "9+1.2",
            "9-ea+", "9-ea+0", "9-ea+1", "9-ea+-opt", "9-ea+1-opt", "9-ea+1-opt.2-3", "9-ea+1.2",
            "9-a+1-", "9-a+b", "9-+", "9-+1", "9+1+2", "9-ea-foo+1", "9+-foo_bar", "9-ea-1_2",
            " 9", "9 ", "\n9",
            "2147483647", "2147483648", "9+2147483647", "9+2147483648",
            "99999999999999999999.0", "99999999999999999999.1", "9.99999999999999999999",
            "9-99999999999999999999999999999999", "9-ea+99999999999999999999-!",
            "\u0661", "9-\u0661", "9+\u0661",
            "25.0.1+8-LTS-27", "17.0.10+7", "1.8.0"
        };
        for (String input : inputs) {
            checkParse(input);
        }

        checkDeprecated(Runtime.Version.parse("25.1.2.3+4-opt"));

        String[][] pairs = {
            {"9", "9"},
            {"9", "10"},
            {"9", "12"},
            {"9", "9.0.1"},
            {"9.0.1", "9"},
            {"9.0.1", "9.1"},
            {"9.1", "9.0.0.1"},
            {"9.1.2", "9.1.5"},
            {"9.1.2", "9.1.2.3.4"},
            {"9-ea", "9"},
            {"9", "9-ea"},
            {"9-0", "9-1"},
            {"9-2", "9-10"},
            {"9-10", "9-9"},
            {"9-02", "9-2"},
            {"9-00", "9-0"},
            {"9-000010", "9-9"},
            {"9-000002", "9-10"},
            {"9-000000000000000000000000002", "9-02"},
            {"9-000000000000000000000000002", "9-03"},
            {"9-99999999999999999999999", "9-100000000000000000000000"},
            {"9-99999999999999999999999", "9-a"},
            {"9-9", "9-a"},
            {"9-a", "9-9"},
            {"9-9", "9-9a"},
            {"9-9a", "9-10"},
            {"9-0a", "9-1"},
            {"9-0a", "9-a"},
            {"9-alpha", "9-beta"},
            {"9-alpha", "9-ALPHA"},
            {"9-Beta", "9-alpha"},
            {"9-ea+99", "9"},
            {"9-ea+99", "9+1"},
            {"9-ea", "9-ea+0"},
            {"9-ea", "9-ea-a"},
            {"9-ea-a", "9-ea+0"},
            {"9", "9+0"},
            {"9", "9+1"},
            {"9+1", "9+5"},
            {"9+5", "9+1"},
            {"9+2", "9+10"},
            {"9+1", "9+1-a"},
            {"9", "9+-a"},
            {"9+-2", "9+-10"},
            {"9+-02", "9+-2"},
            {"9+-a", "9+-b"},
            {"9+-2", "9+-a"},
            {"9+-a", "9+-a"},
            {"9+1-a", "9+2"},
            {"9+1-a", "9+1-b"},
            {"9+1-a", "9+1-a"},
            {"9-ea-z", "9-ea-a"},
        };
        for (String[] pair : pairs) {
            checkCompare(pair[0], pair[1]);
        }

        try {
            rv.compareTo(null);
            System.out.println("compareTo(null) OK");
        } catch (NullPointerException e) {
            System.out.println("compareTo(null) NPE");
        }
        try {
            rv.compareToIgnoreOptional(null);
            System.out.println("compareToIgnoreOptional(null) OK");
        } catch (NullPointerException e) {
            System.out.println("compareToIgnoreOptional(null) NPE");
        }
        System.out.println("eq null=" + rv.equals(null)
                + " eq str=" + rv.equals(rv.toString())
                + " eqIgn null=" + rv.equalsIgnoreOptional(null)
                + " eqIgn str=" + rv.equalsIgnoreOptional(rv.toString()));
        System.out.println("eq self=" + Runtime.Version.parse("25+1-a")
                .equals(Runtime.Version.parse("25+1-a"))
                + " hashMatch=" + (Runtime.Version.parse("25+1-a").hashCode()
                == Runtime.Version.parse("25+1-a").hashCode()));
    }
}
